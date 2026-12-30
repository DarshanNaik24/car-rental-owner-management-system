package com.carrental.common.service;

import org.springframework.web.multipart.MultipartFile;

/**
 * Storage abstraction implemented by:
 * - LocalFileStorageService (local/non-prod profiles)
 * - CloudinaryFileStorageService (prod profile on Render)
 */
public interface FileStorageService {

    /**
     * Validates and stores an uploaded image, returning its public/accessible URL.
     */
    String storeFile(MultipartFile file, String subFolder);

    /**
     * Deletes a previously stored image by its URL (best-effort, ignores legacy/missing files).
     */
    void deleteFile(String fileUrl);
}
