package com.garagepro.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "platform_settings")
public class PlatformSetting {
    @Id
    private Long id = 1L;

    @Column(nullable = false)
    private double defaultSearchRadiusKm = 15.0;

    @Column(nullable = false)
    private double defaultServiceFeeInr = 499.0;

    @Column(nullable = false)
    private boolean paymentsEnabled = true;

    @Column(nullable = false)
    private boolean liveTrackingEnabled = true;

    @Column(nullable = false)
    private String platformBanner = "24/7 Verified Roadside Assistance & Smart Garage Network";

    public PlatformSetting() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public double getDefaultSearchRadiusKm() { return defaultSearchRadiusKm; }
    public void setDefaultSearchRadiusKm(double defaultSearchRadiusKm) { this.defaultSearchRadiusKm = defaultSearchRadiusKm; }
    public double getDefaultServiceFeeInr() { return defaultServiceFeeInr; }
    public void setDefaultServiceFeeInr(double defaultServiceFeeInr) { this.defaultServiceFeeInr = defaultServiceFeeInr; }
    public boolean isPaymentsEnabled() { return paymentsEnabled; }
    public void setPaymentsEnabled(boolean paymentsEnabled) { this.paymentsEnabled = paymentsEnabled; }
    public boolean isLiveTrackingEnabled() { return liveTrackingEnabled; }
    public void setLiveTrackingEnabled(boolean liveTrackingEnabled) { this.liveTrackingEnabled = liveTrackingEnabled; }
    public String getPlatformBanner() { return platformBanner; }
    public void setPlatformBanner(String platformBanner) { this.platformBanner = platformBanner; }
}
