package ph.luxestay.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RoomView(UUID id, String slug, String name, String description, int maxGuests,
                       BigDecimal pricePerNight, List<ImageView> images, List<BedView> beds, List<String> amenities,
                       Boolean available) {
    public record ImageView(String url, String altText, int sortOrder) {}
    public record BedView(String bedType, String size, int count, String illustrationUrl) {}
}
