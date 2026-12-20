package edu.rutmiit.reservation.service.config;

import edu.rutmiit.reservation.service.model.AppUserEntity;
import edu.rutmiit.reservation.service.model.ReservationEntity;
import edu.rutmiit.reservation.service.repository.AppUserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class ReservationAccess {
    private final AppUserRepository users;

    public ReservationAccess(AppUserRepository users) {
        this.users = users;
    }

    public String username() {
        return currentUser().getUsername();
    }

    public AppUserEntity currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            throw new AccessDeniedException("Login required");
        }
        AppUserEntity user;
        if (authentication instanceof JwtAuthenticationToken token) {
            String subject = token.getToken().getSubject();
            if (subject == null) throw new AccessDeniedException("User subject required");
            try {
                user = users.findByOidcSubject(UUID.fromString(subject))
                        .orElseThrow(() -> new AccessDeniedException("User account not linked"));
            } catch (IllegalArgumentException exception) {
                throw new AccessDeniedException("Invalid user subject");
            }
        } else {
            user = users.findByUsername(authentication.getName())
                    .orElseThrow(() -> new AccessDeniedException("User account not found"));
        }
        if (!user.isEnabled()) throw new AccessDeniedException("User account disabled");
        return user;
    }

    public boolean isOperator() {
        currentUser();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_OPERATOR".equals(authority.getAuthority()));
    }

    public void requireOwnerOrOperator(ReservationEntity reservation) {
        AppUserEntity user = currentUser();
        if (!isOperator() && !reservation.getOwner().getId().equals(user.getId())) {
            throw new AccessDeniedException("Reservation belongs to another user");
        }
    }
}
