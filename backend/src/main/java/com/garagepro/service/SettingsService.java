package com.garagepro.service;

import com.garagepro.dto.ApiDtos.PlatformSettingRequest;
import com.garagepro.entity.PlatformSetting;
import com.garagepro.repository.PlatformSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingsService {
    private final PlatformSettingRepository settings;

    public SettingsService(PlatformSettingRepository settings) {
        this.settings = settings;
    }

    @Transactional
    public PlatformSetting get() {
        return settings.findById(1L).orElseGet(() -> {
            PlatformSetting ps = new PlatformSetting();
            ps.setId(1L);
            return settings.save(ps);
        });
    }

    @Transactional
    public PlatformSetting update(PlatformSettingRequest req) {
        if (req.defaultSearchRadiusKm() < 1 || req.defaultSearchRadiusKm() > 500) {
            throw new IllegalArgumentException("Search radius must be between 1 and 500 km");
        }
        if (req.defaultServiceFeeInr() < 0 || req.defaultServiceFeeInr() > 500000) {
            throw new IllegalArgumentException("Default service fee must be between 0 and 500000 INR");
        }
        PlatformSetting ps = get();
        ps.setDefaultSearchRadiusKm(req.defaultSearchRadiusKm());
        ps.setDefaultServiceFeeInr(req.defaultServiceFeeInr());
        ps.setPaymentsEnabled(req.paymentsEnabled());
        ps.setLiveTrackingEnabled(req.liveTrackingEnabled());
        if (req.platformBanner() != null && !req.platformBanner().isBlank()) {
            String banner = req.platformBanner().trim();
            ps.setPlatformBanner(banner.length() > 200 ? banner.substring(0, 200) : banner);
        }
        return settings.save(ps);
    }
}
