package com.carrental.common.service;

import com.carrental.common.exception.BusinessException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

/**
 * Validates uploaded image MIME types, extensions, file sizes, AND actual file magic bytes.
 */
final class ImageValidationUtil {

    static final long MAX_FILE_SIZE_BYTES = 10L * 1024L * 1024L; // 10 MB (free-tier safe)

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
            "image/gif",
            "image/avif"
    );

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            ".jpg", ".jpeg", ".png", ".webp", ".gif", ".avif"
    );

    private ImageValidationUtil() {
    }

    static String validateAndExtractExtension(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("Cannot upload empty file.");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new BusinessException("Image size exceeds the 10 MB limit.");
        }

        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType.toLowerCase())) {
            throw new BusinessException("Invalid file type. Allowed formats: JPEG, PNG, WEBP, GIF, AVIF.");
        }

        String originalFilename = file.getOriginalFilename();
        String extension = "";
        if (originalFilename != null && originalFilename.contains(".")) {
            extension = originalFilename.substring(originalFilename.lastIndexOf(".")).toLowerCase();
        }
        if (!extension.isEmpty() && !ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BusinessException("Invalid file extension. Allowed extensions: .jpg, .jpeg, .png, .webp, .gif, .avif");
        }

        verifyImageMagicBytes(file);
        return extension;
    }

    private static void verifyImageMagicBytes(MultipartFile file) {
        byte[] header = new byte[12];
        int bytesRead;
        try (InputStream is = file.getInputStream()) {
            bytesRead = is.read(header);
        } catch (IOException ex) {
            throw new BusinessException("Unable to inspect uploaded file content.");
        }
        if (bytesRead < 4) {
            throw new BusinessException("Uploaded file is too small to be a valid image.");
        }

        boolean isJpeg = (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8 && (header[2] & 0xFF) == 0xFF;
        boolean isPng = bytesRead >= 8
                && (header[0] & 0xFF) == 0x89 && header[1] == 0x50
                && header[2] == 0x4E && header[3] == 0x47
                && header[4] == 0x0D && header[5] == 0x0A
                && header[6] == 0x1A && header[7] == 0x0A;
        boolean isGif = header[0] == 'G' && header[1] == 'I' && header[2] == 'F' && header[3] == '8';
        boolean isWebp = bytesRead >= 12
                && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P';
        boolean isAvif = bytesRead >= 12
                && header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p'
                && (header[8] == 'a' && header[9] == 'v' && header[10] == 'i' && (header[11] == 'f' || header[11] == 's'));

        if (!isJpeg && !isPng && !isGif && !isWebp && !isAvif) {
            throw new BusinessException("File content does not match a valid image format (JPEG, PNG, WEBP, GIF, or AVIF).");
        }
    }

    static String sanitizeSubFolder(String subFolder) {
        if (subFolder == null || subFolder.trim().isEmpty()) {
            return "general";
        }
        return subFolder.trim().toLowerCase().replaceAll("[^a-z0-9_-]", "");
    }
}
