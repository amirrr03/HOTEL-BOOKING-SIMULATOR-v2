package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.UUID;

@Entity @Table(name = "blocked_date")
public class BlockedDate {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "room_unit_id") private RoomUnit roomUnit;
    @Column(name = "start_date") private LocalDate startDate;
    @Column(name = "end_date") private LocalDate endDate;
    @Column(length = 240) private String reason;
    protected BlockedDate() {}
    public RoomUnit getRoomUnit() { return roomUnit; }
}
