package ph.luxestay.api.dto;
import java.util.UUID;
import java.math.BigDecimal;
public record HotelView(UUID id, String name, String description, String address, BigDecimal latitude,
                        BigDecimal longitude, String phone, String email, String timezone) {}
