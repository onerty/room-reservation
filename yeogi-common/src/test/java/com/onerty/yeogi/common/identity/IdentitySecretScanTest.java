package com.onerty.yeogi.common.identity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 저장소에 개인 키가 없음(NFR6.2). git이 추적하는 파일과 추가 예정 파일에서 PEM 개인 키 머리글을 찾습니다. */
class IdentitySecretScanTest {

    private static final String[] HEADERS = {"-----BEGIN " + "PRIVATE KEY-----", "-----BEGIN " + "RSA PRIVATE KEY-----"};

    @Test
    void noPrivateKeyIsCommitted() throws IOException, InterruptedException {
        Path root = Path.of(System.getProperty("user.dir")).getParent();
        Process process = new ProcessBuilder("git", "ls-files", "--cached", "--others", "--exclude-standard")
                .directory(root.toFile()).redirectErrorStream(true).start();
        List<String> files = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        assertThat(process.waitFor()).isZero();
        assertThat(files).isNotEmpty();
        List<String> offending = new ArrayList<>();
        for (String name : files) {
            Path file = root.resolve(name);
            if (!Files.isRegularFile(file) || Files.size(file) > 2_000_000) {
                continue;
            }
            String text = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
            for (String header : HEADERS) {
                if (text.contains(header)) {
                    offending.add(name);
                }
            }
        }
        assertThat(offending).isEmpty();
    }
}
