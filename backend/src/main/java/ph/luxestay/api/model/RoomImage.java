package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.util.UUID;

@Entity @Table(name = "room_image")
public class RoomImage {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "room_id") private Room room;
    @Column(name = "image_url", columnDefinition = "text") private String imageUrl;
    @Column(name = "alt_text", length = 240) private String altText;
    @Column(name = "sort_order") private int sortOrder;
    protected RoomImage() {}
    public String getImageUrl() { return imageUrl; }
    public String getAltText() { return altText; }
    public int getSortOrder() { return sortOrder; }
}
