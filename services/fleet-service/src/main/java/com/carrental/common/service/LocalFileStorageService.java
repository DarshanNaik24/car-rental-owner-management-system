package com.carrental.common.service;

import com.carrental.common.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * Local filesystem image storage used for local development (non-prod profiles).
 */
@Service
@Profile("!prod")
public class LocalFileStorageService implements FileStorageService {

    private final Path fileStorageLocation;

    public LocalFileStorageService(@Value("${app.storage.upload-dir:uploads}") String uploadDir) {
        this.fileStorageLocation = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.fileStorageLocation);
        } catch (Exception ex) {
            throw new BusinessException("Could not create directory for uploads: " + ex.getMessage());
        }
    }

    @Override
    public String storeFile(MultipartFile file, String subFolder) {
        String fileExtension = ImageValidationUtil.validateAndExtractExtension(file);
        String safeSubFolder = ImageValidationUtil.sanitizeSubFolder(subFolder);
        String newFileName = UUID.randomUUID() + fileExtension;

        try {
            Path targetDir = this.fileStorageLocation.resolve(safeSubFolder).normalize();
            Files.createDirectories(targetDir);

            Path targetLocation = targetDir.resolve(newFileName).normalize();
            if (!targetLocation.startsWith(this.fileStorageLocation)) {
                throw new BusinessException("Invalid upload path.");
            }
            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, targetLocation, StandardCopyOption.REPLACE_EXISTING);
            }
            return "/api/uploads/" + safeSubFolder + "/" + newFileName;
        } catch (IOException ex) {
            throw new BusinessException("Failed to store file: " + ex.getMessage());
        }
    }

    @Override
    public void deleteFile(String fileUrl) {
        if (fileUrl == null || !fileUrl.startsWith("/api/uploads/")) {
            return;
        }
        try {
            String relative = fileUrl.substring("/api/uploads/".length());
            Path target = this.fileStorageLocation.resolve(relative).normalize();
            if (target.startsWith(this.fileStorageLocation)) {
                Files.deleteIfExists(target);
            }
        } catch (Exception ignored) {
            // Best-effort cleanup
        }
    }
}
