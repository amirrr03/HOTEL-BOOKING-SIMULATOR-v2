package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.util.UUID;

@Entity @Table(name="room_amenity")
public class RoomAmenity {
    @Id private UUID id;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="room_id") private Room room;
    @Column(nullable=false,length=100) private String name;
    @Column(name="sort_order",nullable=false) private int sortOrder;
    protected RoomAmenity(){}
    public String getName(){return name;}
    public int getSortOrder(){return sortOrder;}
}
