package com.decoupledx.teammanagement.ranking.adapter.persistence;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyDatasetDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyDatasetSource;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
class LocalLegacyDatasetSource implements LegacyDatasetSource {

    private static final String PINNED_SHA256 = "f51ad0a6474f0bc9ce4245a4f03b9255d2708fbbc64f5248f5393f95c56a6821";
    private static final int MAX_BYTES = 256 * 1024;
    private final String location;
    private final ObjectMapper json;

    LocalLegacyDatasetSource(@Value("${app.ranking.legacy-import-file:}") String location, ObjectMapper json) {
        this.location = location;
        this.json = json;
    }

    @Override
    public LegacyDatasetDataValue load() {
        if (location.isBlank()) {
            throw new BusinessException(ErrorCode.LEGACY_IMPORT_UNAVAILABLE);
        }
        byte[] content = read();
        if (content.length > MAX_BYTES || !PINNED_SHA256.equals(digest(content))) {
            throw new BusinessException(ErrorCode.LEGACY_IMPORT_INVALID);
        }
        return PinnedLegacyMapping.parse(PINNED_SHA256, json.readTree(content));
    }

    private byte[] read() {
        try (var stream = Files.newInputStream(Path.of(location))) {
            return stream.readNBytes(MAX_BYTES + 1);
        } catch (IOException failure) {
            throw new BusinessException(ErrorCode.LEGACY_IMPORT_UNAVAILABLE);
        }
    }

    private static String digest(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException missingJdkAlgorithm) {
            throw new IllegalStateException("SHA-256 is unavailable", missingJdkAlgorithm);
        }
    }
}
