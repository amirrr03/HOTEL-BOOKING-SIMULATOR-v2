package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.util.UUID;

@Entity @Table(name = "bed_configuration")
public class BedConfiguration {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "room_id") private Room room;
    @Column(name = "bed_type", length = 30) private String bedType;
    @Column(length = 30) private String size;
    @Column(name = "bed_count") private int count;
    @Column(name = "illustration_url", columnDefinition = "text") private String illustrationUrl;
    protected BedConfiguration() {}
    public String getBedType() { return bedType; }
    public String getSize() { return size; }
    public int getCount() { return count; }
    public String getIllustrationUrl() { return illustrationUrl; }
}
