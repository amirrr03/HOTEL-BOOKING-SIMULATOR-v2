package ph.luxestay.api.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ph.luxestay.api.model.BookingPayment;
import java.util.Optional;
import java.util.UUID;

public interface BookingPaymentRepository extends JpaRepository<BookingPayment, UUID> {
    Optional<BookingPayment> findByBooking_Id(UUID bookingId);
}
