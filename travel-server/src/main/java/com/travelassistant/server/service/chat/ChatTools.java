package com.travelassistant.server.service.chat;

import static com.travelassistant.server.service.chat.formatter.ChatResultFormatter.brief;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.travelassistant.server.infrastructure.baidu.BaiduAgentPlanClient;
import com.travelassistant.server.infrastructure.jumdata.JumdataScenicClient;
import com.travelassistant.server.repository.AttractionStore;
import com.travelassistant.server.service.agent.orchestration.AgentOrchestrator;
import com.travelassistant.server.service.agent.vote.JudgeProviderConfiguration;
import com.travelassistant.server.service.agent.vote.VoteOrchestrator;
import com.travelassistant.server.service.attraction.WuhanSearch;
import com.travelassistant.server.service.chat.formatter.ChatResultFormatter;
import com.travelassistant.server.service.chat.tools.AttractionTool;
import com.travelassistant.server.service.chat.tools.FoodTool;
import com.travelassistant.server.service.chat.tools.PlaceTool;
import com.travelassistant.server.service.chat.tools.PlanningTool;
import com.travelassistant.server.service.chat.tools.RouteTool;
import com.travelassistant.server.service.chat.tools.TicketTool;
import com.travelassistant.server.service.chat.tools.VoteTool;
import com.travelassistant.server.service.chat.tools.WeatherTool;
import com.travelassistant.server.service.map.MapTools;
import com.travelassistant.server.service.place.PlaceResolver;
import com.travelassistant.server.service.ticket.TicketService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 声明模型可用的工具，解析调用参数，并将请求分发到对应的业务工具。 */
@Component
public class ChatTools {
    private static final Logger log = LoggerFactory.getLogger(ChatTools.class);

    /**
     * 一次工具执行的结果。{@code card} 为 null 表示这次没有可渲染的卡片。
     *
     * <p>{@code disclaimers} 是契约 1.1 的结构化核验声明：由工具按本次返回的字段状态上报 code， 以及 Provider 通过 {@code
     * AgentResult} 上报的 code，逐层透到界面统一渲染；工具摘要里不再写免责话术。
     */
    public record Outcome(boolean ok, String summary, Card card, List<String> disclaimers) {
        public Outcome(boolean ok, String summary, Card card) {
            this(ok, summary, card, List.of());
        }

        public Outcome {
            disclaimers = disclaimers == null ? List.of() : List.copyOf(disclaimers);
        }

        /** 合并 Provider 上报与工具字段级判定的 code，按首次出现顺序去重。 */
        public Outcome plusDisclaimers(java.util.Collection<String> extra) {
            if (extra == null || extra.isEmpty()) {
                return this;
            }
            java.util.LinkedHashSet<String> codes = new java.util.LinkedHashSet<>(disclaimers);
            codes.addAll(extra);
            return new Outcome(ok, summary, card, List.copyOf(codes));
        }
    }

    /** 前端要渲染的卡片：{@code type} 决定用哪个渲染器，{@code intent} 仅行程/美食信封才有。 */
    public record Card(String type, String intent, Object data) {}

    private final PlaceTool placeTool;
    private final AttractionTool attractions;

    @Autowired(required = false)
    private WuhanSearch wuhan;

    Outcome preferences(
            String city, String q, int limit, String raw, Double maximum, String visitAt) {
        if (wuhan == null) return new Outcome(false, "偏好检索不可用", null);
        String context = (raw == null ? "" : raw) + " " + q;
        if (context.contains("免费")
                || context.contains("免门票")
                || context.contains("免票")
                || context.contains("不收费")) maximum = 0.0;
        var cap =
                java.util.regex.Pattern.compile(
                                "(?:门票|票价|预算|不超过|最多|上限|低于|至多)[^0-9，。]{0,5}([0-9]+(?:[.][0-9]+)?)元|([0-9]+(?:[.][0-9]+)?)元(?:以内|以下)")
                        .matcher(context);
        if (cap.find()) {
            double value = Double.parseDouble(cap.group(1) == null ? cap.group(2) : cap.group(1));
            maximum = maximum == null ? value : Math.min(maximum, value);
        }
        if (visitAt == null) {
            var clock =
                    java.util.regex.Pattern.compile("(下午|晚上|上午|早上)?([0-9]{1,2})点([0-9]{1,2})?")
                            .matcher(context);
            if (clock.find()) {
                int hour = Integer.parseInt(clock.group(2));
                if (hour < 12 && ("下午".equals(clock.group(1)) || "晚上".equals(clock.group(1))))
                    hour += 12;
                visitAt =
                        String.format(
                                java.util.Locale.ROOT,
                                "%02d:%02d",
                                hour,
                                clock.group(3) == null ? 0 : Integer.parseInt(clock.group(3)));
            } else if (context.matches("(?s).*([0-9]+:[0-9]{2}|[0-9]{4}-[0-9]{2}-[0-9]{2}).*"))
                visitAt = context;
        }
        var result = wuhan.search(city, q, limit, constrained(context), maximum, visitAt, raw);
        return new Outcome(
                !result.rows().isEmpty(),
                result.summary(),
                result.pending() || result.rows().isEmpty()
                        ? null
                        : new Card("places", null, result.rows()));
    }

    static boolean constrained(String text) {
        return text != null
                && text.matches(
                        "(?s).*(免费|免票|门票|预算|元|开放|闭馆|限时|晚上|早上|下午|上午|预约|不收费|几点|周[一二三四五六日末]|今天|明天|附近|公里|必须|只要|不要|无障碍|[0-9]+点).*");
    }

    private final WeatherTool weatherTool;
    private final RouteTool routeTool;
    private final FoodTool foodTool;
    private final PlanningTool planningTool;
    private final TicketTool ticketTool;
    private final VoteTool voting;
    private final ObjectMapper mapper;

    @Autowired
    public ChatTools(
            PlaceResolver places,
            AttractionStore store,
            AgentOrchestrator orchestrator,
            VoteOrchestrator votes,
            ObjectMapper mapper,
            MapTools maps,
            TicketService tickets,
            BaiduAgentPlanClient agentPlan,
            JumdataScenicClient jumdata) {
        this.placeTool = new PlaceTool(places);
        this.attractions =
                new AttractionTool(store, maps, tickets, agentPlan, jumdata, orchestrator);
        this.weatherTool = new WeatherTool(orchestrator);
        this.routeTool = new RouteTool(orchestrator);
        this.foodTool = new FoodTool(store, maps, orchestrator);
        this.planningTool = new PlanningTool(orchestrator, mapper);
        this.ticketTool = new TicketTool(orchestrator);
        this.voting = new VoteTool(votes, mapper);
        this.mapper = mapper;
    }

    /** 为在添加 Jumdata 提供程序之前构建的调用方提供的兼容性构造函数。 */
    public ChatTools(
            PlaceResolver places,
            AttractionStore store,
            AgentOrchestrator orchestrator,
            VoteOrchestrator votes,
            ObjectMapper mapper,
            MapTools maps,
            TicketService tickets,
            BaiduAgentPlanClient agentPlan) {
        this(places, store, orchestrator, votes, mapper, maps, tickets, agentPlan, null);
    }

    /** 保留无 Agent Plan 配置的直接构造入口，便于旧调用方和离线测试复用。 */
    public ChatTools(
            PlaceResolver places,
            AttractionStore store,
            AgentOrchestrator orchestrator,
            VoteOrchestrator votes,
            ObjectMapper mapper,
            MapTools maps,
            TicketService tickets) {
        this(places, store, orchestrator, votes, mapper, maps, tickets, null, null);
    }

    /** 工具声明、界面名称、所需上下文和执行入口在同一处注册。 */
    enum Context {
        NONE,
        REQUEST,
        CARDS
    }

    @FunctionalInterface
    private interface Handler {
        Outcome execute(ChatTools tools, JsonNode args, String userRawRequest);
    }

    private record Definition(
            String name,
            String label,
            Context context,
            Handler handler,
            String description,
            Map<String, Object> properties,
            List<String> required) {
        Definition {
            if (!properties.keySet().containsAll(required)) {
                throw new IllegalArgumentException("工具缺少必填字段定义：" + name);
            }
        }

        Map<String, Object> specification() {
            Map<String, Object> parameters =
                    Map.of("type", "object", "properties", properties, "required", required);
            Map<String, Object> function =
                    Map.of("name", name, "description", description, "parameters", parameters);
            return Map.of("type", "function", "function", function);
        }
    }

    private static final List<Definition> DEFINITIONS =
            List.of(
                    new Definition(
                            "resolve_place",
                            "核实地名",
                            Context.NONE,
                            (tools, args, userRawRequest) -> tools.placeTool.resolvePlace(args),
                            "核实地名属于哪座城市、是不是具体景点；不确定归属时先调它。",
                            Map.of("name", str("地名原文，如「武当山」")),
                            List.of("name")),
                    new Definition(
                            "recommend_attractions_by_preference",
                            "查武汉偏好",
                            Context.REQUEST,
                            (tools, args, raw) ->
                                    tools.preferences(
                                            args.path("city").asText(),
                                            args.path("preferences").asText(),
                                            args.path("limit").asInt(5),
                                            raw,
                                            args.path("maxTicketCny").isNumber()
                                                    ? args.path("maxTicketCny").asDouble()
                                                    : null,
                                            args.path("visitAt").asText(null)),
                            "仅武汉未点名偏好。只据返回证据解释，待确认项不可称满足条件。",
                            Map.of(
                                    "city",
                                    str("城市"),
                                    "preferences",
                                    str("只传偏好短语"),
                                    "limit",
                                    Map.of("type", "integer"),
                                    "visitAt",
                                    str("到访时间"),
                                    "maxTicketCny",
                                    Map.of("type", "number")),
                            List.of("city", "preferences")),
                    new Definition(
                            "search_attractions",
                            "查点名景点",
                            Context.REQUEST,
                            (tools, args, userRawRequest) ->
                                    tools.attractions.searchAttractions(args, userRawRequest),
                            "按用户明确提到的景点名称或类别关键词筛选，只返回名称匹配的结果。"
                                    + "用户点名景点/博物馆等类别时用它，多项放在 keywords；不要改成全市景点列表。"
                                    + "优先查询聚美智数景点 API 的名称、地址、票价与开放时间；未配置或未命中时再走百度 Agent Plan 和现有景点数据。",
                            Map.of(
                                    "city",
                                    str("城市名，如「武汉」"),
                                    "keywords",
                                    Map.of(
                                            "type",
                                            "array",
                                            "items",
                                            str("景点名或类别，如「武汉欢乐谷」「博物馆」"),
                                            "description",
                                            "用户明确提到的一个或多个景点名称或类别"),
                                    "limit",
                                    Map.of("type", "integer", "description", "结果总数上限，默认 6")),
                            List.of("city", "keywords")),
                    new Definition(
                            "list_attractions",
                            "查景点",
                            Context.REQUEST,
                            (tools, args, userRawRequest) ->
                                    tools.attractions.listAttractions(args, userRawRequest),
                            "仅用于全市泛推荐，点名或类别用 search_attractions，武汉偏好用偏好工具。"
                                    + "门票、开放时间、等级和来源只按工具结果陈述，缺失时说未返回/未核验。",
                            Map.of(
                                    "city",
                                    str("城市名，如「武汉」"),
                                    "limit",
                                    Map.of("type", "integer", "description", "默认 6，上限 10")),
                            List.of("city")),
                    new Definition(
                            "get_weather",
                            "查天气",
                            Context.NONE,
                            (tools, args, userRawRequest) -> tools.weatherTool.weather(args),
                            "查某城市未来几天天气预报（非实况）。问天气、带伞、穿什么用它。",
                            Map.of(
                                    "city",
                                    str("城市名，如「天津」"),
                                    "days",
                                    Map.of("type", "integer", "description", "默认 3，最多 4")),
                            List.of("city")),
                    new Definition(
                            "book_ticket",
                            "问票务",
                            Context.NONE,
                            (tools, args, userRawRequest) -> tools.ticketTool.ticket(args),
                            "按一句自然语言查购票：官方入口、购票方法、还缺哪些条件。只给入口与" + "方法，不代下单、不查余票、不退款。",
                            Map.of("message", str("购票原话，保留年龄、日期、人数，如「两个成人下周六去黄鹤楼」")),
                            List.of("message")),
                    new Definition(
                            "get_inspiration",
                            "找灵感",
                            Context.REQUEST,
                            (tools, args, userRawRequest) ->
                                    tools.attractions.inspiration(args, userRawRequest),
                            "按地名给灵感候选。用户说「不知道去哪」「随便逛逛」用它，传原始地名。"
                                    + "优先查询聚美智数景点 API，未配置或未命中时再走百度 Agent Plan 和现有景点数据；"
                                    + "门票、开放时间、等级和来源只按工具结果陈述，缺失时说未返回/未核验。",
                            Map.of("city", str("地名，如「黄梅」")),
                            List.of("city")),
                    new Definition(
                            "vote_plan",
                            "评委投票",
                            Context.CARDS,
                            (tools, args, userRawRequest) -> tools.voting.votePlan(args),
                            "三位评委（票务/美食/停车）两轮投票选方案：先汇总本轮工具结果成逐日草案，"
                                    + "再生成多套侧重候选评分。用户想比较省钱/美食/少走路时用，先查过景点与餐馆；耗时，闲聊别调。",
                            Map.of(
                                    "city",
                                    str("目的地城市，如「武汉」"),
                                    "days",
                                    Map.of("type", "integer", "description", "游玩天数"),
                                    "travelers",
                                    Map.of("type", "integer", "description", "同行人数，含本人"),
                                    "budget",
                                    Map.of("type", "number", "description", "预算上限，单位元"),
                                    "preferences",
                                    Map.of(
                                            "type",
                                            "array",
                                            "items",
                                            Map.of("type", "string"),
                                            "description",
                                            "只能取：自然/人文/美食/亲子/摄影/购物/夜游/温泉/海岛/慢节奏")),
                            List.of("city")),
                    new Definition(
                            "find_food",
                            "找餐馆",
                            Context.NONE,
                            (tools, args, userRawRequest) -> tools.foodTool.food(args),
                            "查某城市真实餐馆候选（人均、评分、距离）。问吃什么、有什么好吃的先调它，再按「先特色菜、后餐馆」组织回答；没有本地景点坐标时会用地图对城市名的地理编码结果作明确搜索参考点。",
                            Map.of("city", str("城市名，如「武汉」")),
                            List.of("city")),
                    new Definition(
                            "draft_itinerary",
                            "排行程",
                            Context.REQUEST,
                            (tools, args, userRawRequest) ->
                                    tools.planningTool.plan(args, userRawRequest),
                            "按城市与天数出逐日草案（候选景点、步行段、预算、待补问题）。"
                                    + "用户说出地名/景点即用它出一版草案；没给天数就省略 days，系统按可查候选景点量自动排，日期与预算标待定。",
                            Map.of(
                                    "city",
                                    str("城市名，如「武汉」"),
                                    "days",
                                    Map.of("type", "integer", "description", "1~30"),
                                    "travelers",
                                    Map.of("type", "integer", "description", "同行人数，含本人"),
                                    "budget",
                                    Map.of("type", "number", "description", "预算上限，单位元"),
                                    "preferences",
                                    Map.of(
                                            "type",
                                            "array",
                                            "items",
                                            Map.of("type", "string"),
                                            "description",
                                            "只能取：自然/人文/美食/亲子/摄影/购物/夜游/温泉/海岛/慢节奏"),
                                    "departDate",
                                    str("出发日期 YYYY-MM-DD，不知道就省略"),
                                    "returnDate",
                                    str("返回日期 YYYY-MM-DD，不知道就省略"),
                                    "details",
                                    Map.of(
                                            "type",
                                            "object",
                                            "description",
                                            "增量继承用户已确认信息：origin, seniors, children, mobility, dietaryRestrictions字符串数组, mustVisit字符串数组, hotel, transportMode(WALKING/DRIVING/TRANSIT/CYCLING), maxWalkingMeters单段步行上限, restDays整数数组为仅休息日, onlyMustVisit明确只保留必去点时true, localTransportPreference市内打车TAXI, maxAttractionsPerDay每天景点上限, visitDays对象为用户指定景点名到游览日的映射（1至30）, transportPreference跨城交通要求原话（高铁/飞机等，不得用市内交通覆盖）, excludedAttractionIds字符串数组, confirmedGroupCosts按费用键填全团CNY金额，vehicles车辆数，originCity出发城市/arrivalCity到达城市用于地图跨城换乘参考（非余票），queries对象含priorityDays整数数组和可选maxRouteCalls/maxFoodCalls/maxGeocodeCalls/maxDurationMillis；用户要求补查某天时设置priorityDays。只传用户提供的值")),
                            List.of("city", "days")),
                    new Definition(
                            "route_plan",
                            "查路线",
                            Context.NONE,
                            (tools, args, userRawRequest) -> tools.routeTool.routePlan(args),
                            "算两点之间的步行 / 驾车 / 公交距离与耗时（高德路径规划），"
                                    + "返回值是接口预估，不含等车、排队与检票时间。"
                                    + "用户问「怎么走」「多远」「走过去要多久」「打车方便吗」时用它。"
                                    + "起点终点填知识库收录的景点名，一次只算两点；一段行程最多调五次，"
                                    + "不要为了凑完整就把每天都串一遍，地图额度没有本地限流。",
                            Map.of(
                                    "origin",
                                    str("起点景点名，例如「黄鹤楼」"),
                                    "destination",
                                    str("终点景点名，例如「东湖听涛景区」"),
                                    "mode",
                                    str("出行方式：walking 步行 / driving 驾车 / transit 公交，默认 walking"),
                                    "city",
                                    str("城市名，公交路线请填，例如「武汉」")),
                            List.of("origin", "destination")));

    private static final Map<String, Definition> BY_NAME =
            DEFINITIONS.stream()
                    .collect(
                            java.util.stream.Collectors.toUnmodifiableMap(
                                    Definition::name, java.util.function.Function.identity()));
    public static final List<Map<String, Object>> SPECS =
            DEFINITIONS.stream().map(Definition::specification).toList();

    static String label(String name) {
        Definition definition = lookup(name);
        return definition == null ? name : definition.label();
    }

    static Context contextFor(String name) {
        Definition definition = lookup(name);
        return definition == null ? Context.NONE : definition.context();
    }

    private static Definition lookup(String name) {
        return name == null ? null : BY_NAME.get(name);
    }

    /** 执行一次工具调用；任何异常都收敛成一句可读的失败摘要，不把堆栈丢给模型。 */
    public Outcome execute(String name, String rawArgs) {
        return execute(name, rawArgs, List.of(), null);
    }

    /** 仅投票工具接收本轮已汇集的卡片。内部字段无需由模型生成。 */
    public Outcome execute(String name, String rawArgs, List<Card> collected) {
        return execute(name, rawArgs, collected, null);
    }

    /** 将本轮原始用户问题传给 Agent Plan，避免把完整需求压缩成关键词。 */
    public Outcome execute(
            String name, String rawArgs, List<Card> collected, String userRawRequest) {
        Definition definition = lookup(name);
        if (definition == null) {
            return new Outcome(false, "没有名为 " + name + " 的工具，请从给定工具里选择。", null);
        }
        JsonNode args = read(rawArgs);
        if (definition.context() == Context.CARDS
                && collected != null
                && !collected.isEmpty()
                && args instanceof ObjectNode node) {
            node.set(
                    JudgeProviderConfiguration.COLLECTED_CARDS_KEY,
                    mapper.valueToTree(compactCards(collected)));
        }
        try {
            return definition.handler().execute(this, args, userRawRequest);
        } catch (RuntimeException e) {
            log.warn("工具 {} 执行失败：{}", name, e.getMessage());
            return new Outcome(
                    false,
                    "调用 " + name + " 失败：" + brief(e.getMessage()) + "。" + "可以换个参数再试，或直接告诉用户这次没查到。",
                    null);
        }
    }

    private JsonNode read(String raw) {
        if (raw == null || raw.isBlank()) {
            return mapper.createObjectNode();
        }
        try {
            JsonNode node = mapper.readTree(raw);
            return node == null || node.isNull() ? mapper.createObjectNode() : node;
        } catch (Exception e) {
            // 模型偶尔给一段不合法 JSON：当作没给参数，由各工具自己报缺参
            return mapper.createObjectNode();
        }
    }

    public static final class Arguments {
        private Arguments() {}

        public static String text(JsonNode args, String field) {
            JsonNode node = args == null ? null : args.get(field);
            if (node == null || node.isNull()) {
                return null;
            }
            String s = node.asText("").strip();
            return s.isEmpty() ? null : s;
        }

        public static int number(JsonNode args, String field, int fallback) {
            JsonNode node = args == null ? null : args.get(field);
            if (node == null || node.isNull()) {
                return fallback;
            }
            if (node.isNumber()) {
                return node.asInt();
            }
            try {
                return Integer.parseInt(node.asText("").strip());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        public static double decimal(JsonNode args, String field, double fallback) {
            JsonNode node = args == null ? null : args.get(field);
            if (node == null || node.isNull()) {
                return fallback;
            }
            if (node.isNumber()) {
                return node.asDouble();
            }
            try {
                return Double.parseDouble(node.asText("").strip());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        public static List<String> strings(JsonNode args, String field) {
            JsonNode node = args == null ? null : args.get(field);
            if (node == null || node.isNull()) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            if (node.isArray()) {
                node.forEach(
                        item -> {
                            String s = item.asText("").strip();
                            if (!s.isEmpty()) {
                                out.add(s);
                            }
                        });
            } else {
                String s = node.asText("").strip();
                if (!s.isEmpty()) {
                    out.add(s);
                }
            }
            return out;
        }
    }

    /** 卡片全量转给主 Agent，但单轮设上限，避免把整份对话塞进投票上下文。 */
    private static List<Map<String, Object>> compactCards(List<Card> cards) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Card card : cards) {
            if (out.size() >= 12) {
                break;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("type", card.type());
            row.put("intent", card.intent());
            row.put("data", compactCardData(card.data()));
            out.add(row);
        }
        return out;
    }

    private static Object compactCardData(Object data) {
        if (data instanceof List<?> list && list.size() > 12) {
            return new ArrayList<>(list.subList(0, 12));
        }
        if (data instanceof Map<?, ?> map && map.size() > 20) {
            Map<String, Object> cut = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (cut.size() >= 20) {
                    break;
                }
                if (entry.getKey() instanceof String key) {
                    cut.put(key, entry.getValue());
                }
            }
            return cut;
        }
        return data;
    }

    private static Map<String, Object> str(String description) {
        return Map.of("type", "string", "description", description);
    }

    static int requestedDryWindowDays(String request) {
        return PlanningTool.requestedDryWindowDays(request);
    }

    static String dryWindowEvidence(Map<?, ?> weather, int requiredDays, Object tripDaysRaw) {
        return ChatResultFormatter.dryWindowEvidence(weather, requiredDays, tripDaysRaw);
    }
}
