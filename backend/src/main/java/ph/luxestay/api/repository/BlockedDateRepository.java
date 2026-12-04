package ph.luxestay.api.repository;
import org.springframework.data.jpa.repository.JpaRepository;
import ph.luxestay.api.model.BlockedDate;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
public interface BlockedDateRepository extends JpaRepository<BlockedDate, UUID> {
    List<BlockedDate> findByRoomUnit_IdInAndStartDateLessThanAndEndDateGreaterThan(List<UUID> unitIds, LocalDate endExclusive, LocalDate startExclusive);
    boolean existsByRoomUnit_IdAndStartDateLessThanAndEndDateGreaterThan(UUID roomUnitId, LocalDate endExclusive, LocalDate startExclusive);
}
