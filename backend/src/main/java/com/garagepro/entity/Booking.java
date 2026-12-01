package com.garagepro.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "bookings")
public class Booking {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private AppUser customer;

    @ManyToOne(optional = false)
    @JoinColumn(name = "garage_id", nullable = false)
    private Garage garage;

    @ManyToOne
    @JoinColumn(name = "vehicle_id")
    private Vehicle vehicle;

    @ManyToOne
    @JoinColumn(name = "mechanic_id")
    private Mechanic mechanic;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ServiceType serviceType = ServiceType.ROADSIDE_ASSISTANCE;

    private String requestedService;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BookingStatus status = BookingStatus.REQUESTED;

    @Column(nullable = false, length = 2000)
    private String problemDescription;

    private String customerAddress;
    private Double latitude;
    private Double longitude;
    private Double mechanicLatitude;
    private Double mechanicLongitude;
    private boolean liveTrackingEnabled = false;
    private LocalDateTime mechanicLocationUpdatedAt;

    private String photoUrl;
    private String estimatedArrival;
    private Double estimatedPrice;
    private String ownerNote;

    private Double finalPrice;

    @Column(length = 64)
    private String mechanicAccessToken;

    @Version
    @Column(columnDefinition = "bigint default 0")
    private Long version;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    public Booking() {}

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public AppUser getCustomer() { return customer; }
    public void setCustomer(AppUser customer) { this.customer = customer; }
    public Garage getGarage() { return garage; }
    public void setGarage(Garage garage) { this.garage = garage; }
    public Vehicle getVehicle() { return vehicle; }
    public void setVehicle(Vehicle vehicle) { this.vehicle = vehicle; }
    public Mechanic getMechanic() { return mechanic; }
    public void setMechanic(Mechanic mechanic) { this.mechanic = mechanic; }
    public ServiceType getServiceType() { return serviceType; }
    public void setServiceType(ServiceType serviceType) { this.serviceType = serviceType; }
    public String getRequestedService() { return requestedService; }
    public void setRequestedService(String requestedService) { this.requestedService = requestedService; }
    public BookingStatus getStatus() { return status; }
    public void setStatus(BookingStatus status) { this.status = status; }
    public String getProblemDescription() { return problemDescription; }
    public void setProblemDescription(String problemDescription) { this.problemDescription = problemDescription; }
    public String getCustomerAddress() { return customerAddress; }
    public void setCustomerAddress(String customerAddress) { this.customerAddress = customerAddress; }
    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }
    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }
    public Double getMechanicLatitude() { return mechanicLatitude; }
    public void setMechanicLatitude(Double mechanicLatitude) { this.mechanicLatitude = mechanicLatitude; }
    public Double getMechanicLongitude() { return mechanicLongitude; }
    public void setMechanicLongitude(Double mechanicLongitude) { this.mechanicLongitude = mechanicLongitude; }
    public boolean isLiveTrackingEnabled() { return liveTrackingEnabled; }
    public void setLiveTrackingEnabled(boolean liveTrackingEnabled) { this.liveTrackingEnabled = liveTrackingEnabled; }
    public LocalDateTime getMechanicLocationUpdatedAt() { return mechanicLocationUpdatedAt; }
    public void setMechanicLocationUpdatedAt(LocalDateTime mechanicLocationUpdatedAt) { this.mechanicLocationUpdatedAt = mechanicLocationUpdatedAt; }
    public String getPhotoUrl() { return photoUrl; }
    public void setPhotoUrl(String photoUrl) { this.photoUrl = photoUrl; }
    public String getEstimatedArrival() { return estimatedArrival; }
    public void setEstimatedArrival(String estimatedArrival) { this.estimatedArrival = estimatedArrival; }
    public Double getEstimatedPrice() { return estimatedPrice; }
    public void setEstimatedPrice(Double estimatedPrice) { this.estimatedPrice = estimatedPrice; }
    public String getOwnerNote() { return ownerNote; }
    public void setOwnerNote(String ownerNote) { this.ownerNote = ownerNote; }
    public Double getFinalPrice() { return finalPrice; }
    public void setFinalPrice(Double finalPrice) { this.finalPrice = finalPrice; }
    public String getMechanicAccessToken() { return mechanicAccessToken; }
    public void setMechanicAccessToken(String mechanicAccessToken) { this.mechanicAccessToken = mechanicAccessToken; }
    public Long getVersion() { return version; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
