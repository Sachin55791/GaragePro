package com.garagepro.controller;

import com.garagepro.dto.ApiDtos.*;
import com.garagepro.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register/customer")
    public Map<String, Object> registerCustomer(@Valid @RequestBody RegisterRequest req) {
        return auth.registerCustomer(req);
    }

    @PostMapping("/register/owner")
    public Map<String, Object> registerOwner(@Valid @RequestBody OwnerRegisterRequest req) {
        return auth.registerOwner(req);
    }

    @PostMapping("/login")
    public Map<String, Object> login(@Valid @RequestBody LoginRequest req) {
        return auth.login(req);
    }
}
