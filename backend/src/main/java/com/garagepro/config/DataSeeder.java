package com.garagepro.config;

import com.garagepro.entity.AppUser;
import com.garagepro.entity.PlatformSetting;
import com.garagepro.entity.Role;
import com.garagepro.repository.PlatformSettingRepository;
import com.garagepro.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Seeds the single Super Admin (forced to change password at first login) and the platform settings row. */
@Configuration
public class DataSeeder {
    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    @Value("${app.admin.email}")
    private String adminEmail;

    @Value("${app.admin.password}")
    private String adminPassword;

    @Value("${app.admin.name}")
    private String adminName;

    @Value("${app.admin.phone}")
    private String adminPhone;

    @Bean
    public CommandLineRunner seedData(UserRepository users,
                                     PlatformSettingRepository settings,
                                     PasswordEncoder encoder) {
        return args -> {
            if (users.countByRole(Role.SUPER_ADMIN) == 0) {
                AppUser admin = new AppUser();
                admin.setName(adminName);
                admin.setEmail(adminEmail.trim().toLowerCase());
                admin.setPhone(adminPhone);
                admin.setPassword(encoder.encode(adminPassword));
                admin.setRole(Role.SUPER_ADMIN);
                admin.setActive(true);
                admin.setMustChangePassword(true);
                users.save(admin);
                log.warn("Seeded Super Admin '{}'. A password change is required at first login.", admin.getEmail());
            }
            if (!settings.existsById(1L)) {
                PlatformSetting setting = new PlatformSetting();
                setting.setId(1L);
                settings.save(setting);
            }
        };
    }
}
