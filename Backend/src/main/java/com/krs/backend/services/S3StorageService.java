package com.krs.backend.services;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;

@Slf4j
@Service
public class S3StorageService {

    public static final String S3_REF_PREFIX = "s3://";
    private static final int MAX_STORED_KEY_LENGTH = 230;

    @Value("${aws.s3.endpoint:}")
    private String endpointUrl;

    @Value("${aws.s3.access-key:}")
    private String accessKey;

    @Value("${aws.s3.secret-key:}")
    private String secretKey;

    @Value("${aws.s3.region:ap-southeast-1}")
    private String region;

    @Value("${aws.s3.enabled:false}")
    private boolean enabled;

    @Value("${aws.s3.bucket:krs-assets}")
    private String bucketName;

    private S3Client s3Client;
    private S3Presigner s3Presigner;

    public String getBucketName() {
        return bucketName;
    }

    public boolean isEnabled() {
        return enabled && s3Client != null;
    }

    public boolean isS3Reference(String storedPath) {
        return storedPath != null && storedPath.startsWith(S3_REF_PREFIX);
    }

    public String toReference(String key) {
        return S3_REF_PREFIX + key;
    }

    public String extractKey(String storedPath) {
        if (!isS3Reference(storedPath)) {
            return storedPath;
        }
        return storedPath.substring(S3_REF_PREFIX.length());
    }

    public String buildSafeKey(String prefix, String fileName) {
        String normalizedPrefix = (prefix == null ? "" : prefix.trim()).replaceAll("^/+|/+$", "");
        String basePrefix = normalizedPrefix.isEmpty() ? "" : normalizedPrefix + "/";
        int maxNameLen = Math.max(20, MAX_STORED_KEY_LENGTH - basePrefix.length() - S3_REF_PREFIX.length());
        String safeName = fileName;
        if (safeName.length() > maxNameLen) {
            int dotIndex = safeName.lastIndexOf('.');
            if (dotIndex > 0 && dotIndex > safeName.length() - 12) {
                String ext = safeName.substring(dotIndex);
                safeName = safeName.substring(0, Math.max(1, maxNameLen - ext.length())) + ext;
            } else {
                safeName = safeName.substring(0, maxNameLen);
            }
        }
        return basePrefix + safeName;
    }

    @PostConstruct
    public void init() {
        if (!enabled) {
            log.info("External S3 object storage is disabled; using local file storage fallback.");
            return;
        }
        if (isBlank(endpointUrl) || isBlank(accessKey) || isBlank(secretKey) || isBlank(bucketName)) {
            log.warn("External S3 object storage is enabled, but endpoint/credentials/bucket are incomplete. Falling back to local storage.");
            return;
        }

        AwsBasicCredentials credentials = AwsBasicCredentials.create(accessKey.trim(), secretKey.trim());
        StaticCredentialsProvider credentialsProvider = StaticCredentialsProvider.create(credentials);

        S3Configuration serviceConfiguration = S3Configuration.builder()
                .pathStyleAccessEnabled(true)
                .build();

        URI endpointUri = URI.create(endpointUrl.trim());
        Region awsRegion = Region.of(region.trim());

        this.s3Client = S3Client.builder()
                .endpointOverride(endpointUri)
                .region(awsRegion)
                .credentialsProvider(credentialsProvider)
                .serviceConfiguration(serviceConfiguration)
                .build();

        this.s3Presigner = S3Presigner.builder()
                .endpointOverride(endpointUri)
                .region(awsRegion)
                .credentialsProvider(credentialsProvider)
                .serviceConfiguration(serviceConfiguration)
                .build();

        log.info("External S3 object storage initialized for bucket '{}' in region '{}'.", bucketName, region);
    }

    public String uploadFile(String key, InputStream inputStream, long contentLength, String contentType) {
        PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                .bucket(bucketName)
                .key(key)
                .contentType(contentType != null && !contentType.isBlank() ? contentType : "application/octet-stream")
                .build();

        s3Client.putObject(putObjectRequest, RequestBody.fromInputStream(inputStream, contentLength));
        return generatePresignedUrl(key);
    }

    public String uploadObject(String key, InputStream inputStream, long contentLength, String contentType) throws IOException {
        if (!isEnabled()) {
            throw new IOException("External S3 object storage is not initialized.");
        }
        try {
            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                    .bucket(bucketName)
                    .key(key)
                    .contentType(contentType != null && !contentType.isBlank() ? contentType : "application/octet-stream")
                    .build();
            s3Client.putObject(putObjectRequest, RequestBody.fromInputStream(inputStream, contentLength));
            return toReference(key);
        } catch (SdkException ex) {
            log.error("S3 upload failed for key '{}': {}", key, ex.getMessage());
            throw new IOException("Failed to store file in object storage: " + ex.getMessage(), ex);
        }
    }

    public ResponseInputStream<GetObjectResponse> openObjectStream(String key) throws IOException {
        if (!isEnabled()) {
            throw new IOException("External S3 object storage is not initialized.");
        }
        try {
            GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                    .bucket(bucketName)
                    .key(key)
                    .build();
            return s3Client.getObject(getObjectRequest);
        } catch (SdkException ex) {
            log.error("S3 download failed for key '{}': {}", key, ex.getMessage());
            throw new IOException("Failed to read file from object storage: " + ex.getMessage(), ex);
        }
    }

    public void deleteObject(String key) {
        if (!isEnabled() || isBlank(key)) {
            return;
        }
        try {
            DeleteObjectRequest deleteRequest = DeleteObjectRequest.builder()
                    .bucket(bucketName)
                    .key(key)
                    .build();
            s3Client.deleteObject(deleteRequest);
        } catch (SdkException ex) {
            log.warn("S3 delete failed for key '{}': {}", key, ex.getMessage());
        }
    }

    public String generatePresignedUrl(String key) {
        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(bucketName)
                .key(key)
                .build();

        GetObjectPresignRequest getObjectPresignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofHours(1))
                .getObjectRequest(getObjectRequest)
                .build();

        PresignedGetObjectRequest presignedRequest = s3Presigner.presignGetObject(getObjectPresignRequest);
        return presignedRequest.url().toString();
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
