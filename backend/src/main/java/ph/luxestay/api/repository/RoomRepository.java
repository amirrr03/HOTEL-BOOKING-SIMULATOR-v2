package ph.luxestay.api.repository;
import org.springframework.data.jpa.repository.JpaRepository;
import ph.luxestay.api.model.Room;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
public interface RoomRepository extends JpaRepository<Room, UUID> {
    List<Room> findByActiveTrueAndMaxGuestsGreaterThanEqualAndPricePerNightLessThanEqualOrderByPricePerNightAsc(int guests, BigDecimal maxPrice);
    List<Room> findByActiveTrueOrderByPricePerNightAsc();
    Optional<Room> findBySlugAndActiveTrue(String slug);
}
