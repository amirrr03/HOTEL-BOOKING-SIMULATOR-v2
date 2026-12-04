package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.util.UUID;

@Entity @Table(name = "room_unit")
public class RoomUnit {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "room_id") private Room room;
    @Column(name = "room_number", length = 30) private String roomNumber;
    private boolean active;
    protected RoomUnit() {}
    public UUID getId() { return id; }
    public Room getRoom() { return room; }
    public String getRoomNumber() { return roomNumber; }
    public boolean isActive() { return active; }
}
