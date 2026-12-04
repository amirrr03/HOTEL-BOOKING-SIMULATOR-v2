package ph.luxestay.api.dto;
import java.time.LocalDate;
import java.util.List;
public record AvailabilityView(String roomSlug, LocalDate from, LocalDate to, List<DayView> days) {
    public record DayView(LocalDate date, boolean available) {}
}
