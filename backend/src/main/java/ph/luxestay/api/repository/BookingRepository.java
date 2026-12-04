package ph.luxestay.api.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ph.luxestay.api.model.Booking;
import ph.luxestay.api.model.BookingStatus;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, UUID> {
    Optional<Booking> findByClientRequestKey(String clientRequestKey);
    Optional<Booking> findByReference(String reference);
    Optional<Booking> findByReferenceAndCustomerUserId(String reference, UUID customerUserId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.reference = :reference")
    Optional<Booking> lockByReference(@Param("reference") String reference);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.reference = :reference and b.customerUserId = :userId")
    Optional<Booking> lockByReferenceAndCustomer(@Param("reference") String reference,@Param("userId") UUID userId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> lockById(@Param("id") UUID id);
    Optional<Booking> findByReferenceAndStatusAccessTokenHash(String reference, String tokenHash);
    List<Booking> findTop100ByStatusAndHoldExpiresAtLessThanOrderByHoldExpiresAtAsc(BookingStatus status, Instant now);

    @Query("select (count(b) > 0) from Booking b where b.roomUnit.id = :unitId and b.status in :activeStatuses and b.checkIn < :checkOut and b.checkOut > :checkIn")
    boolean hasOverlappingBooking(@Param("unitId") UUID unitId, @Param("activeStatuses") List<BookingStatus> activeStatuses,
                                  @Param("checkIn") LocalDate checkIn, @Param("checkOut") LocalDate checkOut);

    @Query("select (count(b) > 0) from Booking b where b.id <> :bookingId and b.roomUnit.id = :unitId and b.status in :activeStatuses and b.checkIn < :checkOut and b.checkOut > :checkIn")
    boolean hasOverlappingBookingExcept(@Param("bookingId") UUID bookingId,@Param("unitId") UUID unitId,@Param("activeStatuses") List<BookingStatus> activeStatuses,
                                  @Param("checkIn") LocalDate checkIn,@Param("checkOut") LocalDate checkOut);

    @Query("select distinct b.roomUnit.id from Booking b where b.roomUnit.id in :unitIds and b.status in :activeStatuses and b.checkIn < :checkOut and b.checkOut > :checkIn")
    Set<UUID> findOccupiedUnits(@Param("unitIds") List<UUID> unitIds, @Param("activeStatuses") List<BookingStatus> activeStatuses,
                                @Param("checkIn") LocalDate checkIn, @Param("checkOut") LocalDate checkOut);

    @Query(value="select distinct room_unit_id from reschedule_adjustment where room_unit_id in (:unitIds) and status='PENDING' and proposed_check_in < :checkOut and proposed_check_out > :checkIn",nativeQuery=true)
    Set<UUID> findUnitsHeldByReschedule(@Param("unitIds") List<UUID> unitIds,@Param("checkIn") LocalDate checkIn,@Param("checkOut") LocalDate checkOut);

    @Query(value="select exists(select 1 from reschedule_adjustment where room_unit_id=:unitId and status='PENDING' and proposed_check_in<:checkOut and proposed_check_out>:checkIn)",nativeQuery=true)
    boolean hasPendingRescheduleForUnit(@Param("unitId") UUID unitId,@Param("checkIn") LocalDate checkIn,@Param("checkOut") LocalDate checkOut);
}
