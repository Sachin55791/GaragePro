package com.garagepro.service;

import com.garagepro.entity.AppUser;
import com.garagepro.entity.Role;
import com.garagepro.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.NoSuchElementException;

@Service
public class CurrentUserService {
    private final UserRepository users;

    public CurrentUserService(UserRepository users) {
        this.users = users;
    }

    public AppUser get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null || "anonymousUser".equals(auth.getName())) {
            throw new SecurityException("Authentication required");
        }
        AppUser user = users.findByEmail(auth.getName().toLowerCase())
                .orElseThrow(() -> new NoSuchElementException("User account not found"));
        if (!user.isActive()) {
            throw new SecurityException("Account is deactivated. Contact Super Admin.");
        }
        return user;
    }

    public void require(Role role) {
        AppUser user = get();
        if (user.getRole() != role) {
            throw new SecurityException("Access denied: " + role + " role required");
        }
    }
}
