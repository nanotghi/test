package com.jumpmap.donation.chzzk;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

/** 토큰을 JSON 파일로 저장/복원합니다. 리프레시 토큰은 갱신할 때마다 바뀌므로 즉시 저장해야 합니다. */
public final class TokenStore {

    private final Path file;

    public TokenStore(Path file) {
        this.file = file;
    }

    public Path getFile() {
        return file;
    }

    /** 저장된 토큰이 없거나 읽을 수 없으면 null. */
    public Tokens load() {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            Map<String, Object> m = MiniJson.asObject(MiniJson.parse(text));
            String access = MiniJson.getString(m, "accessToken");
            String refresh = MiniJson.getString(m, "refreshToken");
            Long expiresAt = m == null ? null : MiniJson.toLong(m.get("expiresAt"));
            if (access == null || refresh == null) {
                return null;
            }
            return new Tokens(access, refresh, expiresAt == null ? 0L : expiresAt);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public void save(Tokens t) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        if (dir != null) {
            Files.createDirectories(dir);
        }
        String json = "{\"accessToken\":" + MiniJson.quote(t.accessToken)
                + ",\"refreshToken\":" + MiniJson.quote(t.refreshToken)
                + ",\"expiresAt\":" + t.expiresAtMillis + "}";
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(tmp, json.getBytes(StandardCharsets.UTF_8));
        try {
            Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {
            // 윈도우 등 POSIX 권한이 없는 환경
        }
        try {
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public void delete() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // 삭제 실패는 무시
        }
    }
}
