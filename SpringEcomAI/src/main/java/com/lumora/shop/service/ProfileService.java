package com.lumora.shop.service;

import com.lumora.shop.exception.ResourceNotFoundException;
import com.lumora.shop.model.AppUser;
import com.lumora.shop.model.dto.ProfileResponse;
import com.lumora.shop.model.dto.UpdateProfileRequest;
import com.lumora.shop.repo.UserRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProfileService {

    private final UserRepo userRepo;

    public ProfileService(UserRepo userRepo) {
        this.userRepo = userRepo;
    }

    @Transactional(readOnly = true)
    public ProfileResponse get(String email) {
        AppUser user = userRepo.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        return toResponse(user);
    }

    @Transactional
    public ProfileResponse update(String email, UpdateProfileRequest request) {
        AppUser user = userRepo.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        user.setFullName(request.fullName().trim());
        user.setPhone(blankToNull(request.phone()));
        user.setAddressLine1(blankToNull(request.addressLine1()));
        user.setAddressLine2(blankToNull(request.addressLine2()));
        user.setCity(blankToNull(request.city()));
        user.setState(blankToNull(request.state()));
        user.setPincode(blankToNull(request.pincode()));
        return toResponse(userRepo.save(user));
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static ProfileResponse toResponse(AppUser user) {
        return new ProfileResponse(
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.getAddressLine1(),
                user.getAddressLine2(),
                user.getCity(),
                user.getState(),
                user.getPincode());
    }
}
