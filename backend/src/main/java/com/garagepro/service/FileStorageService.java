package com.garagepro.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.garagepro.domain.ImageSniffer;
import com.garagepro.entity.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Image upload. Uses Cloudinary (signed REST upload) when CLOUDINARY_* variables are set,
 * otherwise stores validated files in the local uploads directory and serves them from /uploads/**.
 */
@Service
public class FileStorageService {
    private static final long MAX_BYTES = 5L * 1024L * 1024L;

    /** category -> roles allowed to upload into it */
    private static final Map<String, Set<Role>> CATEGORY_ROLES = Map.of(
            "garages", Set.of(Role.SHOP_OWNER),
            "workshops", Set.of(Role.SHOP_OWNER),
            "mechanics", Set.of(Role.SHOP_OWNER),
            "vehicles", Set.of(Role.CUSTOMER),
            "breakdowns", Set.of(Role.CUSTOMER)
    );

    @Value("${app.upload.dir:uploads}")
    private String uploadDir;

    @Value("${app.cloudinary.cloud-name:}")
    private String cloudName;

    @Value("${app.cloudinary.api-key:}")
    private String apiKey;

    @Value("${app.cloudinary.api-secret:}")
    private String apiSecret;

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public boolean cloudinaryConfigured() {
        return !cloudName.isBlank() && !apiKey.isBlank() && !apiSecret.isBlank();
    }

    public String storageMode() {
        return cloudinaryConfigured() ? "CLOUDINARY" : "LOCAL_DISK";
    }

    public String storeImage(MultipartFile file, String category, Role uploaderRole) throws IOException {
        Set<Role> allowedRoles = CATEGORY_ROLES.get(category == null ? "" : category);
        if (allowedRoles == null) {
            throw new IllegalArgumentException("Unknown upload category. Use one of: " + String.join(", ", CATEGORY_ROLES.keySet()));
        }
        if (!allowedRoles.contains(uploaderRole)) {
            throw new SecurityException("Your role cannot upload into the '" + category + "' category");
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Image file is required");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("Image size must not exceed 5 MB");
        }
        byte[] data = file.getBytes();
        String type = ImageSniffer.detect(data);
        if (type == null) {
            throw new IllegalArgumentException("Only real JPEG, PNG, WEBP or GIF images are allowed");
        }
        return cloudinaryConfigured() ? uploadToCloudinary(data, type, category) : storeLocally(data, type, category);
    }

    private String storeLocally(byte[] data, String type, String category) throws IOException {
        Path dir = Paths.get(uploadDir).toAbsolutePath().normalize().resolve(category);
        Files.createDirectories(dir);
        String name = UUID.randomUUID() + "." + type;
        Path target = dir.resolve(name).normalize();
        if (!target.startsWith(dir)) {
            throw new IllegalArgumentException("Invalid file path");
        }
        Files.write(target, data);
        return "/uploads/" + category + "/" + name;
    }

    private String uploadToCloudinary(byte[] data, String type, String category) throws IOException {
        try {
            String folder = "garagepro/" + category;
            long timestamp = System.currentTimeMillis() / 1000L;
            String toSign = "folder=" + folder + "&timestamp=" + timestamp + apiSecret;
            String signature = hex(MessageDigest.getInstance("SHA-1").digest(toSign.getBytes(StandardCharsets.UTF_8)));

            String boundary = "----GarageProBoundary" + UUID.randomUUID().toString().replace("-", "");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            writeField(body, boundary, "api_key", apiKey);
            writeField(body, boundary, "timestamp", String.valueOf(timestamp));
            writeField(body, boundary, "folder", folder);
            writeField(body, boundary, "signature", signature);
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"upload." + type
                    + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(data);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.cloudinary.com/v1_1/" + cloudName + "/image/upload"))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode json = mapper.readTree(response.body());
            if (response.statusCode() / 100 != 2 || !json.hasNonNull("secure_url")) {
                String reason = json.path("error").path("message").asText("Cloudinary rejected the upload");
                throw new IllegalStateException("Image storage failed: " + reason);
            }
            return json.get("secure_url").asText();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Image upload was interrupted");
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof IllegalStateException) throw (IllegalStateException) ex;
            throw new IllegalStateException("Image storage is temporarily unavailable");
        } catch (Exception ex) {
            throw new IllegalStateException("Image storage is temporarily unavailable");
        }
    }

    private static void writeField(ByteArrayOutputStream out, String boundary, String name, String value) throws IOException {
        out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n")
                .getBytes(StandardCharsets.UTF_8));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** Only URLs produced by this service are accepted from clients (blocks javascript:/data: and foreign links). */
    public boolean isTrustedMediaUrl(String url) {
        if (url == null || url.isBlank()) return true;
        if (url.startsWith("/uploads/") && !url.contains("..")) return true;
        return url.startsWith("https://res.cloudinary.com/");
    }

    public String requireTrustedUrl(String url) {
        if (!isTrustedMediaUrl(url)) {
            throw new IllegalArgumentException("Image URL must come from the GaragePro upload endpoint");
        }
        return url == null || url.isBlank() ? null : url.trim();
    }
}
