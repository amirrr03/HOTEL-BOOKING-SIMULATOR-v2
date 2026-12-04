package ph.luxestay.api.repository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import ph.luxestay.api.model.RoomUnit;
import java.util.List;
import java.util.UUID;
public interface RoomUnitRepository extends JpaRepository<RoomUnit, UUID> {
    List<RoomUnit> findByRoom_IdAndActiveTrue(UUID roomId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from RoomUnit u where u.room.id = :roomId and u.active = true order by u.roomNumber asc")
    List<RoomUnit> lockActiveUnitsForRoom(@Param("roomId") UUID roomId);
}
