package ph.luxestay.api.controller;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import ph.luxestay.api.repository.RoomRepository;
import ph.luxestay.api.service.NotFoundException;
import ph.luxestay.api.service.RoomImageStorageService;

import java.util.Map;
import java.util.UUID;

@RestController
public class AdminRoomImageController {
    private final JdbcTemplate jdbc;
    private final RoomRepository rooms;
    private final RoomImageStorageService storage;

    public AdminRoomImageController(JdbcTemplate jdbc, RoomRepository rooms, RoomImageStorageService storage) {
        this.jdbc = jdbc;
        this.rooms = rooms;
        this.storage = storage;
    }

    @GetMapping("/api/v1/admin/room-image-storage")
    public Map<String, Boolean> storageStatus() { return Map.of("configured", storage.isConfigured()); }

    @PostMapping(value = "/api/v1/admin/rooms/{id}/images/upload", consumes = "multipart/form-data")
    @Transactional
    public Map<String, Object> upload(@PathVariable UUID id, @RequestPart("file") MultipartFile file,
            @RequestPart("altText") @NotBlank @Size(max = 240) String altText,
            @RequestPart("sortOrder") @Min(0) @Max(10000) int sortOrder,
            @AuthenticationPrincipal Jwt jwt) {
        if (!rooms.existsById(id)) throw new NotFoundException("ROOM_NOT_FOUND", "Room could not be found.");
        try {
            var image = storage.upload(file, id);
            UUID imageId = UUID.randomUUID();
            jdbc.update("insert into room_image(id,room_id,image_url,alt_text,sort_order,storage_provider,storage_public_id) values(?,?,?,?,?,'CLOUDINARY',?)",
                    imageId, id, image.url(), altText.trim(), sortOrder, image.publicId());
            jdbc.update("insert into admin_audit_log(actor_user_id,action,entity_type,entity_id,details) values(?,?,?,?,cast(? as jsonb))",
                    UUID.fromString(jwt.getSubject()), "ROOM_IMAGE_UPLOADED", "room_image", imageId.toString(), "{\"roomId\":\"" + id + "\",\"provider\":\"CLOUDINARY\"}");
            return Map.of("id", imageId, "url", image.url(), "message", "Room photo uploaded.");
        } catch (RoomImageStorageService.StorageUnavailableException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        }
    }
}
