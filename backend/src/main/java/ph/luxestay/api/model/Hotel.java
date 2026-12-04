package ph.luxestay.api.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity @Table(name = "hotel")
public class Hotel {
    @Id private UUID id;
    @Column(length = 160) private String name;
    @Column(columnDefinition = "text") private String description;
    @Column(columnDefinition = "text") private String address;
    @Column(precision = 9, scale = 6) private BigDecimal latitude;
    @Column(precision = 9, scale = 6) private BigDecimal longitude;
    @Column(length = 40) private String phone;
    @Column(length = 254) private String email;
    @Column(length = 60) private String timezone;
    protected Hotel() {}
    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getAddress() { return address; }
    public BigDecimal getLatitude() { return latitude; }
    public BigDecimal getLongitude() { return longitude; }
    public String getPhone() { return phone; }
    public String getEmail() { return email; }
    public String getTimezone() { return timezone; }
}
