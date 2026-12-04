package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity @Table(name = "room")
public class Room {
    @Id private UUID id;
    @Column(length = 100) private String slug;
    @Column(length = 160) private String name;
    @Column(columnDefinition = "text") private String description;
    @Column(name = "max_guests") private int maxGuests;
    @Column(name = "price_per_night", precision = 12, scale = 2) private BigDecimal pricePerNight;
    private boolean active;
    @OneToMany(mappedBy = "room", fetch = FetchType.LAZY)
    @OrderBy("sortOrder ASC") private List<RoomImage> images = new ArrayList<>();
    @OneToMany(mappedBy = "room", fetch = FetchType.LAZY)
    private List<BedConfiguration> beds = new ArrayList<>();
    @OneToMany(mappedBy = "room", fetch = FetchType.LAZY)
    @OrderBy("sortOrder ASC") private List<RoomAmenity> amenities = new ArrayList<>();
    protected Room() {}
    public UUID getId() { return id; }
    public String getSlug() { return slug; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public int getMaxGuests() { return maxGuests; }
    public BigDecimal getPricePerNight() { return pricePerNight; }
    public boolean isActive() { return active; }
    public List<RoomImage> getImages() { return images; }
    public List<BedConfiguration> getBeds() { return beds; }
    public List<RoomAmenity> getAmenities() { return amenities; }
}
