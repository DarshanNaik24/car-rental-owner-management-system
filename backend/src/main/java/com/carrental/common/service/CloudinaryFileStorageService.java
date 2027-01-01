package com.carrental.common.service;

import com.carrental.common.exception.BusinessException;
import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * Cloudinary authenticated image storage for production.
 * Credentials are read from CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY, CLOUDINARY_API_SECRET.
 */
@Service
@Profile("prod")
public class CloudinaryFileStorageService implements FileStorageService {

    private final Cloudinary cloudinary;
    private final String baseFolder;

    public CloudinaryFileStorageService(
            @Value("${cloudinary.cloud-name}") String cloudName,
            @Value("${cloudinary.api-key}") String apiKey,
            @Value("${cloudinary.api-secret}") String apiSecret,
            @Value("${cloudinary.folder:car-rental}") String baseFolder) {
        if (cloudName == null || cloudName.isBlank()
                || apiKey == null || apiKey.isBlank()
                || apiSecret == null || apiSecret.isBlank()) {
            throw new IllegalStateException("Cloudinary credentials must be provided via CLOUDINARY_* environment variables in prod profile.");
        }
        this.cloudinary = new Cloudinary(ObjectUtils.asMap(
                "cloud_name", cloudName.trim(),
                "api_key", apiKey.trim(),
                "api_secret", apiSecret.trim(),
                "secure", true
        ));
        this.baseFolder = baseFolder.trim();
    }

    @Override
    @SuppressWarnings("unchecked")
    public String storeFile(MultipartFile file, String subFolder) {
        ImageValidationUtil.validateAndExtractExtension(file);
        String safeSubFolder = ImageValidationUtil.sanitizeSubFolder(subFolder);
        String targetFolder = baseFolder + "/" + safeSubFolder;

        try {
            Map<String, Object> options = ObjectUtils.asMap(
                    "folder", targetFolder,
                    "resource_type", "image",
                    "type", "authenticated",
                    "unique_filename", true,
                    "use_filename", false,
                    "overwrite", false
            );
            Map<String, Object> result = cloudinary.uploader().upload(file.getBytes(), options);
            Object publicId = result.get("public_id");
            if (publicId == null) {
                throw new BusinessException("Cloudinary did not return a public_id for the uploaded image.");
            }
            Object format = result.get("format");
            var urlBuilder = cloudinary.url()
                    .resourceType("image")
                    .type("authenticated")
                    .signed(true)
                    .secure(true);
            if (format != null && !format.toString().isBlank()) {
                urlBuilder.format(format.toString());
            }
            return urlBuilder.generate(publicId.toString());
        } catch (IOException ex) {
            throw new BusinessException("Failed to upload image to Cloudinary: " + ex.getMessage());
        }
    }

    @Override
    public void deleteFile(String fileUrl) {
        String publicId = extractPublicId(fileUrl);
        if (publicId == null) {
            return;
        }
        String assetType = fileUrl.contains("/authenticated/") ? "authenticated" : "upload";
        try {
            cloudinary.uploader().destroy(publicId, ObjectUtils.asMap(
                    "resource_type", "image",
                    "type", assetType
            ));
        } catch (Exception ignored) {
            // Best-effort cleanup after DB commit
        }
    }

    String extractPublicId(String url) {
        if (url == null || !url.contains("res.cloudinary.com")) {
            return null;
        }
        String marker = url.contains("/authenticated/") ? "/authenticated/" : "/upload/";
        int idx = url.indexOf(marker);
        if (idx < 0) {
            return null;
        }
        String afterMarker = url.substring(idx + marker.length());
        if (afterMarker.matches("^s--[^/]+--/.*")) {
            afterMarker = afterMarker.substring(afterMarker.indexOf('/') + 1);
        }
        if (afterMarker.matches("^v\\d+/.*")) {
            afterMarker = afterMarker.substring(afterMarker.indexOf('/') + 1);
        }
        int queryIdx = afterMarker.indexOf('?');
        if (queryIdx > -1) {
            afterMarker = afterMarker.substring(0, queryIdx);
        }
        int dotIdx = afterMarker.lastIndexOf('.');
        if (dotIdx > -1) {
            afterMarker = afterMarker.substring(0, dotIdx);
        }
        return afterMarker.isBlank() ? null : afterMarker;
    }
}
