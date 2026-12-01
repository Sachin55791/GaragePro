package com.garagepro.service;

import com.garagepro.domain.PasswordPolicy;
import com.garagepro.domain.SlidingWindowLimiter;
import com.garagepro.dto.ApiDtos.*;
import com.garagepro.entity.*;
import com.garagepro.exception.TooManyRequestsException;
import com.garagepro.repository.GarageRepository;
import com.garagepro.repository.UserRepository;
import com.garagepro.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AuthService {
    private final UserRepository users;
    private final GarageRepository garages;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final CurrentUserService current;
    /** Hash of a random value so unknown e-mails cost the same time as wrong passwords. */
    private final String dummyHash;
    private final SlidingWindowLimiter failedLogins = new SlidingWindowLimiter(5, 10 * 60 * 1000L);

    public AuthService(UserRepository users, GarageRepository garages, PasswordEncoder encoder, JwtService jwt,
                       CurrentUserService current) {
        this.users = users;
        this.garages = garages;
        this.encoder = encoder;
        this.jwt = jwt;
        this.current = current;
        this.dummyHash = encoder.encode(java.util.UUID.randomUUID().toString());
    }

    @Transactional
    public Map<String, Object> registerCustomer(RegisterRequest req) {
        String email = normalizeEmail(req.email());
        requirePolicy(req.password());
        requireFreeEmail(email);
        users.save(newUser(req.name(), email, req.phone(), req.password(), Role.CUSTOMER));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("message", "Customer registered successfully. Please login.");
        return res;
    }

    @Transactional
    public Map<String, Object> registerOwner(OwnerRegisterRequest req) {
        String email = normalizeEmail(req.email());
        requirePolicy(req.password());
        requireFreeEmail(email);
        AppUser owner = users.save(newUser(req.name(), email, req.phone(), req.password(), Role.SHOP_OWNER));

        Garage garage = new Garage();
        garage.setOwner(owner);
        garage.setName(req.garageName().trim());
        garage.setDescription(blankToNull(req.description()));
        garage.setAddress(req.address().trim());
        garage.setCity(blankToNull(req.city()));
        garage.setState(blankToNull(req.state()));
        garage.setPhone(req.phone().trim());
        garage.setLatitude(req.latitude());
        garage.setLongitude(req.longitude());
        garage.setWorkingHours(blankToNull(req.workingHours()));
        garage.setServices(blankToNull(req.services()));
        garage.setStatus(GarageStatus.PENDING);
        garages.save(garage);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("message", "Garage registration submitted with PENDING status. Super Admin approval is required before it appears in searches.");
        res.put("garageId", garage.getId());
        res.put("status", garage.getStatus().name());
        return res;
    }

    public Map<String, Object> login(LoginRequest req) {
        String email = normalizeEmail(req.email());
        long now = System.currentTimeMillis();
        if (failedLogins.isBlocked(email, now)) {
            throw new TooManyRequestsException("Too many failed login attempts. Try again in a few minutes.");
        }
        AppUser user = users.findByEmail(email).orElse(null);
        boolean ok = encoder.matches(req.password(), user == null ? dummyHash : user.getPassword()) && user != null;
        if (!ok) {
            failedLogins.tryAcquire(email, now);
            throw new SecurityException("Invalid email or password");
        }
        if (!user.isActive()) {
            throw new SecurityException("Your account has been deactivated by the administrator");
        }
        failedLogins.reset(email);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("token", jwt.generate(user.getEmail(), user.getRole().name()));
        res.put("id", user.getId());
        res.put("name", user.getName());
        res.put("email", user.getEmail());
        res.put("phone", user.getPhone());
        res.put("role", user.getRole().name());
        res.put("mustChangePassword", user.isMustChangePassword());
        return res;
    }

    @Transactional
    public Map<String, Object> changePassword(ChangePasswordRequest req) {
        AppUser user = current.get();
        if (!encoder.matches(req.currentPassword(), user.getPassword())) {
            throw new SecurityException("Current password is incorrect");
        }
        String violation = PasswordPolicy.violation(req.newPassword());
        if (violation != null) throw new IllegalArgumentException(violation);
        if (user.getRole() == Role.SUPER_ADMIN && req.newPassword().length() < 10) {
            throw new IllegalArgumentException("Super Admin password must be at least 10 characters");
        }
        if (encoder.matches(req.newPassword(), user.getPassword())) {
            throw new IllegalArgumentException("New password must be different from the current password");
        }
        user.setPassword(encoder.encode(req.newPassword()));
        user.setMustChangePassword(false);
        users.save(user);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("message", "Password changed successfully");
        return res;
    }

    private AppUser newUser(String name, String email, String phone, String rawPassword, Role role) {
        AppUser u = new AppUser();
        u.setName(name.trim());
        u.setEmail(email);
        u.setPhone(phone.trim());
        u.setPassword(encoder.encode(rawPassword));
        u.setRole(role);
        u.setActive(true);
        return u;
    }

    private void requirePolicy(String password) {
        String violation = PasswordPolicy.violation(password);
        if (violation != null) throw new IllegalArgumentException(violation);
    }

    private void requireFreeEmail(String email) {
        if (users.existsByEmail(email)) {
            throw new IllegalStateException("Email is already registered");
        }
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
