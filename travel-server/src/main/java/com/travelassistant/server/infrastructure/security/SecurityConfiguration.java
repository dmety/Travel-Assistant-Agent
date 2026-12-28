package com.travelassistant.server.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SecurityConfiguration {

    /** BCrypt 密码编码器：注册时哈希、登录时比对。 */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${travel.agent.admin-token:}") String adminToken,
            @Value("${travel.rate-limit.login-per-minute:8}") int loginLimit,
            @Value("${travel.rate-limit.register-per-minute:20}") int registerLimit)
            throws Exception {
        ObjectMapper json = new ObjectMapper();

        http
                // 客户端为第一方控制台程序与浏览器 SPA（planner.html / index.html）。会话 Cookie 已
                // HttpOnly + SameSite=Strict（见 application.yml），跨站请求无法携带会话，故禁用 CSRF 令牌
                // ——这是已记录的可接受风险，非缺陷。生产务必启用 HTTPS（SESSION_COOKIE_SECURE=true）
                // 避免明文传输凭据；若将来放宽 SameSite 或引入第三方跨站调用，必须重新启用 CSRF 防护。
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(
                        auth ->
                                auth.requestMatchers(sessionExemptPaths())
                                        .permitAll()
                                        .anyRequest()
                                        .authenticated())

                // 服务端会话：认证成功后创建 HttpSession，并通过 JSESSIONID Cookie 维持。
                .sessionManagement(
                        sm -> sm.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))

                // 未认证请求直接返回 401，便于 JSON 客户端处理（不跳转登录页）。
                .exceptionHandling(
                        ex ->
                                ex.authenticationEntryPoint(
                                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))

                // 表单登录：成功/失败均以 JSON 响应，并自动建立会话与 Cookie。
                .formLogin(
                        form ->
                                form.loginProcessingUrl("/api/login")
                                        .permitAll()
                                        .successHandler(
                                                (req, res, authentication) ->
                                                        writeJson(
                                                                res,
                                                                json,
                                                                HttpStatus.OK,
                                                                Map.of(
                                                                        "authenticated",
                                                                        true,
                                                                        "username",
                                                                        authentication.getName())))
                                        .failureHandler(
                                                (req, res, ex) ->
                                                        writeJson(
                                                                res,
                                                                json,
                                                                HttpStatus.UNAUTHORIZED,
                                                                Map.of(
                                                                        "authenticated",
                                                                        false,
                                                                        "error",
                                                                        "用户名或密码错误"))))

                // 退出：使服务端会话失效并清除 JSESSIONID Cookie。
                .logout(
                        logout ->
                                logout.logoutUrl("/api/logout")
                                        .invalidateHttpSession(true)
                                        .deleteCookies("JSESSIONID")
                                        .logoutSuccessHandler(
                                                (req, res, ex) ->
                                                        writeJson(
                                                                res,
                                                                json,
                                                                HttpStatus.OK,
                                                                Map.of("loggedOut", true))))

                // 管理令牌门禁置于授权过滤器之前：管理路径已在上面 permitAll 与会话解耦，
                // 由本过滤器独立校验 X-Admin-Token；未配置或令牌不符一律 403。
                .addFilterBefore(new AdminTokenFilter(adminToken, json), AuthorizationFilter.class)

                // 登录/注册限流置于认证过滤器之前：超限直接 429，不再走认证与业务逻辑（F7）。
                .addFilterBefore(
                        new RateLimitFilter(new RateLimiter(), json, loginLimit, registerLimit),
                        UsernamePasswordAuthenticationFilter.class)

                // 身份漂移探针：必须放在授权之后，此时 SecurityContext 才是本次请求的最终身份。
                // 每个 API 响应都带 X-Auth-User，前端据此发现「第二个窗口登录后本页已换了账号」。
                .addFilterAfter(new AuthUserHeaderFilter(), AuthorizationFilter.class);

        return http.build();
    }

    private static void writeJson(
            HttpServletResponse response,
            ObjectMapper json,
            HttpStatus status,
            Map<String, Object> body)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(json.writeValueAsString(body));
    }

    /** 这里仅豁免用户会话检查。管理接口仍受 AdminTokenFilter 保护。 */
    private static String[] sessionExemptPaths() {
        return new String[] {
            "/api/health",
            "/api/login",
            "/api/account/register",
            "/api/attractions",
            "/api/attractions/**",
            "/api/tickets",
            "/api/tickets/**",
            "/api/location/status",
            "/api/agent/status",
            "/api/agent/capabilities",
            "/api/demo-orders/products",
            "/api/agent/providers",
            "/api/agent/providers/reload",
            "/api/agent/providers/*/probe",
            "/api/agent/providers/*/shadow",
            "/api/agent/providers/*/activate",
            "/api/agent/providers/*/admission",
            "/api/agent/metrics/model-usage",
            "/api/agent/audit-log",
            "/chat.html",
            "/ticket-assistant.html",
            "/api-console.html",
            "/",
            "/login",
            "/app",
            "/login.html",
            "/app.html",
            "/index.html",
            "/favicon.ico",
            "/api-console",
            "/food",
            "/mobile",
            "/settings",
            "/demo",
            "/explore",
            "/explore.html",
            "/planner.html",
            "/planner",
            "/demo.html",
            "/mobile.html",
            "/settings.html",
            "/food.html",
            "/admin.html",
            "/admin",
            "/mascot/**",
            "/tokens.css",
            "/components.css",
            "/mascot-widget.js",
            "/assets/**"
        };
    }
}
