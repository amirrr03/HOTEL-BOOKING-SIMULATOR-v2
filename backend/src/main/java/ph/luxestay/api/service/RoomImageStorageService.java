package ph.luxestay.api.service;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

@Service
public class RoomImageStorageService {
    private static final long MAX_BYTES = 8L * 1024 * 1024;
    private final String cloudName;
    private final String apiKey;
    private final String apiSecret;

    public RoomImageStorageService(@Value("${app.cloudinary.cloud-name:}") String cloudName,
            @Value("${app.cloudinary.api-key:}") String apiKey,
            @Value("${app.cloudinary.api-secret:}") String apiSecret) {
        this.cloudName = cloudName;
        this.apiKey = apiKey;
        this.apiSecret = apiSecret;
    }

    public boolean isConfigured() {
        return !cloudName.isBlank() && !apiKey.isBlank() && !apiSecret.isBlank();
    }

    public StoredImage upload(MultipartFile file, UUID roomId) {
        if (!isConfigured()) throw new StorageUnavailableException();
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES)
            throw new IllegalArgumentException("Choose an image up to 8 MB.");
        String contentType = file.getContentType();
        if (contentType == null || !java.util.Set.of("image/jpeg", "image/png", "image/webp").contains(contentType.toLowerCase()))
            throw new IllegalArgumentException("Only JPEG, PNG, and WebP images are supported.");
        try {
            byte[] data = file.getBytes();
            if (!hasValidSignature(data, contentType.toLowerCase())) throw new IllegalArgumentException("The file contents do not match its image type.");
            Cloudinary cloudinary = new Cloudinary(ObjectUtils.asMap("cloud_name", cloudName, "api_key", apiKey, "api_secret", apiSecret, "secure", true));
            String publicId = "luxestay/rooms/" + roomId + "/" + UUID.randomUUID();
            Map<?, ?> result = cloudinary.uploader().upload(data, ObjectUtils.asMap("public_id", publicId, "resource_type", "image", "overwrite", false));
            Object secureUrl = result.get("secure_url");
            Object returnedId = result.get("public_id");
            if (!(secureUrl instanceof String url) || !(returnedId instanceof String id) || !url.startsWith("https://"))
                throw new IllegalStateException("Cloudinary returned an invalid image response.");
            return new StoredImage(url, id);
        } catch (IOException ex) {
            throw new IllegalStateException("The room image could not be read.", ex);
        }
    }

    public void delete(String publicId) {
        if (!isConfigured()) throw new StorageUnavailableException();
        try {
            Cloudinary cloudinary = new Cloudinary(ObjectUtils.asMap("cloud_name", cloudName, "api_key", apiKey, "api_secret", apiSecret, "secure", true));
            Map<?, ?> result = cloudinary.uploader().destroy(publicId, ObjectUtils.asMap("resource_type", "image", "invalidate", true));
            if (!"ok".equals(result.get("result")) && !"not found".equals(result.get("result")))
                throw new IllegalStateException("Cloudinary did not confirm removal of the room image.");
        } catch (IOException ex) {
            throw new IllegalStateException("The room image could not be removed from Cloudinary.", ex);
        }
    }

    private boolean hasValidSignature(byte[] b, String type) {
        if (type.equals("image/jpeg")) return b.length > 3 && (b[0]&255)==0xff && (b[1]&255)==0xd8 && (b[2]&255)==0xff;
        if (type.equals("image/png")) return b.length > 8 && (b[0]&255)==0x89 && b[1]==0x50 && b[2]==0x4e && b[3]==0x47 && b[4]==0x0d && b[5]==0x0a && b[6]==0x1a && b[7]==0x0a;
        return type.equals("image/webp") && b.length > 12 && b[0]=='R' && b[1]=='I' && b[2]=='F' && b[3]=='F' && b[8]=='W' && b[9]=='E' && b[10]=='B' && b[11]=='P';
    }

    public record StoredImage(String url, String publicId) {}
    public static class StorageUnavailableException extends RuntimeException {
        public StorageUnavailableException() { super("Room image storage is not configured. Set CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY, and CLOUDINARY_API_SECRET."); }
    }
}
