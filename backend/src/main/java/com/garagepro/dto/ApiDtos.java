package com.garagepro.dto;

import com.garagepro.entity.BookingStatus;
import com.garagepro.entity.ServiceType;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;

public class ApiDtos {
    private static final String PHONE_REGEX = "^[0-9+\\-\\s]{7,18}$";

    public record ApiError(String error, int status, LocalDateTime timestamp) {}

    public record RegisterRequest(
            @NotBlank(message = "Name is required") @Size(max = 100, message = "Name is too long") String name,
            @NotBlank(message = "Email is required") @Email(message = "Valid email is required") @Size(max = 150) String email,
            @NotBlank(message = "Phone is required") @Pattern(regexp = PHONE_REGEX, message = "Enter a valid phone number") String phone,
            @NotBlank(message = "Password is required") String password
    ) {}

    public record LoginRequest(
            @NotBlank(message = "Email is required") @Email(message = "Valid email is required") String email,
            @NotBlank(message = "Password is required") String password
    ) {}

    public record ChangePasswordRequest(
            @NotBlank(message = "Current password is required") String currentPassword,
            @NotBlank(message = "New password is required") String newPassword
    ) {}

    public record OwnerRegisterRequest(
            @NotBlank(message = "Owner name is required") @Size(max = 100) String name,
            @NotBlank(message = "Email is required") @Email(message = "Valid email is required") @Size(max = 150) String email,
            @NotBlank(message = "Phone is required") @Pattern(regexp = PHONE_REGEX, message = "Enter a valid phone number") String phone,
            @NotBlank(message = "Password is required") String password,
            @NotBlank(message = "Garage name is required") @Size(max = 150) String garageName,
            @Size(max = 1500) String description,
            @NotBlank(message = "Garage address is required") @Size(max = 1000) String address,
            @Size(max = 100) String city,
            @Size(max = 100) String state,
            @NotNull(message = "Latitude is required") @DecimalMin(value = "-90", message = "Latitude must be between -90 and 90") @DecimalMax(value = "90", message = "Latitude must be between -90 and 90") Double latitude,
            @NotNull(message = "Longitude is required") @DecimalMin(value = "-180", message = "Longitude must be between -180 and 180") @DecimalMax(value = "180", message = "Longitude must be between -180 and 180") Double longitude,
            @Size(max = 200) String workingHours,
            @Size(max = 500) String services
    ) {}

    public record GarageProfileUpdateRequest(
            @NotBlank(message = "Garage name is required") @Size(max = 150) String name,
            @Size(max = 1500) String description,
            @NotBlank(message = "Address is required") @Size(max = 1000) String address,
            @Size(max = 100) String city,
            @Size(max = 100) String state,
            @Pattern(regexp = "^$|" + PHONE_REGEX, message = "Enter a valid phone number") String phone,
            @DecimalMin(value = "-90", message = "Latitude must be between -90 and 90") @DecimalMax(value = "90", message = "Latitude must be between -90 and 90") Double latitude,
            @DecimalMin(value = "-180", message = "Longitude must be between -180 and 180") @DecimalMax(value = "180", message = "Longitude must be between -180 and 180") Double longitude,
            @Size(max = 200) String workingHours,
            @Size(max = 500) String services,
            String imageUrl,
            @Size(max = 2000) String workshopImages,
            String documentUrl
    ) {}

    public record ProfileUpdateRequest(
            @NotBlank(message = "Name is required") @Size(max = 100) String name,
            @NotBlank(message = "Phone is required") @Pattern(regexp = PHONE_REGEX, message = "Enter a valid phone number") String phone
    ) {}

    public record VehicleRequest(
            @Size(max = 50) String vehicleType,
            @NotBlank(message = "Make is required") @Size(max = 80) String make,
            @NotBlank(message = "Model is required") @Size(max = 80) String model,
            @Size(max = 30) String registrationNumber,
            @Size(max = 30) String fuelType,
            String imageUrl
    ) {}

    public record BookingCreateRequest(
            @NotNull(message = "Garage ID is required") Long garageId,
            Long vehicleId,
            @NotNull(message = "Service type is required") ServiceType serviceType,
            @Size(max = 200) String requestedService,
            @NotBlank(message = "Problem description is required") @Size(max = 2000) String problemDescription,
            @NotBlank(message = "Breakdown address is required") @Size(max = 250) String customerAddress,
            @DecimalMin(value = "-90", message = "Latitude must be between -90 and 90") @DecimalMax(value = "90", message = "Latitude must be between -90 and 90") Double latitude,
            @DecimalMin(value = "-180", message = "Longitude must be between -180 and 180") @DecimalMax(value = "180", message = "Longitude must be between -180 and 180") Double longitude,
            String photoUrl,
            @Size(max = 50) String vehicleType,
            @Size(max = 80) String vehicleMake,
            @Size(max = 80) String vehicleModel,
            @Size(max = 30) String registrationNumber,
            @Size(max = 30) String fuelType
    ) {}

    public record DecisionRequest(
            Boolean approved,
            Boolean accepted,
            @Size(max = 500) String reason
    ) {
        public boolean isApprovedDecision() {
            if (approved != null) return approved;
            if (accepted != null) return accepted;
            throw new IllegalArgumentException("Either approved or accepted boolean must be provided");
        }
    }

    public record MechanicRequest(
            @NotBlank(message = "Mechanic name is required") @Size(max = 100) String name,
            @Pattern(regexp = "^$|" + PHONE_REGEX, message = "Enter a valid phone number") String phone,
            @Size(max = 255) String skills,
            String photoUrl,
            Boolean active
    ) {}

    public record LocationRequest(
            @NotNull(message = "Latitude is required") @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull(message = "Longitude is required") @DecimalMin("-180") @DecimalMax("180") Double longitude
    ) {}

    public record AssignMechanicRequest(
            @NotNull(message = "Mechanic ID is required") Long mechanicId
    ) {}

    public record StatusUpdateRequest(
            @NotNull(message = "Status is required") BookingStatus status,
            @Size(max = 500) String ownerNote,
            @Size(max = 100) String estimatedArrival,
            @DecimalMin(value = "0", message = "Final price cannot be negative") @DecimalMax(value = "500000", message = "Final price is too large") Double finalPrice
    ) {}

    public record ReviewRequest(
            @Min(value = 1, message = "Rating must be between 1 and 5") @Max(value = 5, message = "Rating must be between 1 and 5") int rating,
            @Size(max = 1500) String comment
    ) {}

    public record ComplaintRequest(
            Long bookingId,
            @NotBlank(message = "Subject is required") @Size(max = 200) String subject,
            @NotBlank(message = "Description is required") @Size(max = 2000) String description
    ) {}

    public record ComplaintResolveRequest(
            @NotBlank(message = "A response is required") @Size(max = 2000) String response
    ) {}

    public record UserStatusRequest(boolean active) {}

    public record PlatformSettingRequest(
            double defaultSearchRadiusKm,
            double defaultServiceFeeInr,
            boolean paymentsEnabled,
            boolean liveTrackingEnabled,
            @Size(max = 200) String platformBanner
    ) {}

    public record PaymentOrderRequest(
            @NotNull(message = "Booking ID is required") Long bookingId
    ) {}

    public record PaymentVerifyRequest(
            @NotBlank(message = "Razorpay order ID is required") String razorpayOrderId,
            String razorpayPaymentId,
            String razorpaySignature,
            boolean failed,
            @Size(max = 300) String failureReason
    ) {}

    public record AiChatRequest(@Size(max = 1000, message = "Message is too long (max 1000 characters)") String message) {}
}
