package ph.luxestay.api.repository;
import org.springframework.data.jpa.repository.JpaRepository;
import ph.luxestay.api.model.Hotel;
import java.util.UUID;
public interface HotelRepository extends JpaRepository<Hotel, UUID> {}
