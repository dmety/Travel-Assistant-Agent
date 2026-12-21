package com.travelassistant.server.repository;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** JSON 存储模式的持久化编号计数器。 */
@Component
@ConditionalOnProperty(name = "travel.persistence", havingValue = "json", matchIfMissing = true)
public class JsonRecordIds implements RecordIds {
    private final Path file;

    public JsonRecordIds(@Value("${travel.data-directory}") String directory) {
        file = Path.of(directory).resolve("record-id-counter");
    }

    @Override
    public synchronized String next() {
        try {
            Files.createDirectories(file.getParent());
            try (var channel =
                            FileChannel.open(
                                    file,
                                    StandardOpenOption.CREATE,
                                    StandardOpenOption.READ,
                                    StandardOpenOption.WRITE);
                    var lock = channel.lock()) {
                var buffer = ByteBuffer.allocate(32);
                channel.read(buffer);
                buffer.flip();
                String stored = StandardCharsets.UTF_8.decode(buffer).toString().strip();
                long next = Math.incrementExact(stored.isEmpty() ? 0 : Long.parseLong(stored));
                channel.position(0);
                var bytes = StandardCharsets.UTF_8.encode(Long.toString(next));
                while (bytes.hasRemaining()) {
                    channel.write(bytes);
                }
                channel.truncate(channel.position());
                channel.force(true);
                return Long.toString(next);
            }
        } catch (IOException e) {
            throw new IllegalStateException("无法分配业务编号", e);
        }
    }
}
