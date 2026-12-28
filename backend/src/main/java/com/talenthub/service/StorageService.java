package com.talenthub.service;

import java.io.IOException;
import org.springframework.stereotype.Service;

/**
 * Port de stockage d'objets compatible S3.
 * Implémentation par défaut : stockage local chiffré AES-256-GCM (CvStore).
 * En production S3/MinIO, fournir une implémentation branchée sur STORAGE_MODE=s3.
 */
@Service
public class StorageService {
    public String save(byte[] data, String extension) {
        return CvStore.save(data, extension);
    }

    public byte[] read(String key) throws IOException {
        return CvStore.read(key);
    }

    public void delete(String key) {
        CvStore.delete(key);
    }
}
