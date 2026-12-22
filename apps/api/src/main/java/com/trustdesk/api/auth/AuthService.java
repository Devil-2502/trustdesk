package com.trustdesk.api.auth;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trustdesk.api.security.AuthPrincipal;
import com.trustdesk.api.security.JwtService;
import com.trustdesk.api.tenant.Tenant;
import com.trustdesk.api.tenant.TenantRepository;
import com.trustdesk.api.user.Membership;
import com.trustdesk.api.user.MembershipRepository;
import com.trustdesk.api.user.Role;
import com.trustdesk.api.user.User;
import com.trustdesk.api.user.UserRepository;

@Service
public class AuthService {

    private final UserRepository users;
    private final TenantRepository tenants;
    private final MembershipRepository memberships;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    /**
     * Khi email không tồn tại, vẫn chạy BCrypt với hash giả để thời gian phản hồi
     * giống trường hợp sai mật khẩu. Nếu không, kẻ tấn công đo thời gian là biết email nào có thật.
     */
    private final String dummyHash;

    public AuthService(UserRepository users, TenantRepository tenants, MembershipRepository memberships,
                       PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.tenants = tenants;
        this.memberships = memberships;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.dummyHash = passwordEncoder.encode("timing-attack-dummy-password");
    }

    /** Tạo user, tạo tenant mới và gán user làm OWNER, tất cả trong một transaction. */
    @Transactional
    public TokenResponse register(RegisterRequest request) {
        String email = User.normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            throw new EmailAlreadyUsedException();
        }
        User user = users.save(new User(email, passwordEncoder.encode(request.password())));
        Tenant tenant = tenants.save(new Tenant(request.tenantName().trim()));
        memberships.save(new Membership(user, tenant, Role.OWNER));
        return issueToken(new AuthPrincipal(user.getId(), tenant.getId(), Role.OWNER));
    }

    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest request) {
        Optional<User> found = users.findByEmail(User.normalizeEmail(request.email()));
        if (found.isEmpty()) {
            passwordEncoder.matches(request.password(), dummyHash);
            throw new InvalidCredentialsException();
        }
        User user = found.get();
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        List<Membership> userMemberships = memberships.findAllByUserIdWithTenant(user.getId());
        Membership membership = (request.tenantId() == null
                ? userMemberships.stream().min(Comparator.comparing(Membership::getId))
                : userMemberships.stream()
                    .filter(m -> m.getTenant().getId().equals(request.tenantId()))
                    .findFirst())
            .orElseThrow(TenantAccessDeniedException::new);

        return issueToken(new AuthPrincipal(user.getId(), membership.getTenant().getId(), membership.getRole()));
    }

    /** Đọc role mới nhất từ database, phòng trường hợp role đã đổi sau khi token được cấp. */
    @Transactional(readOnly = true)
    public MeResponse me(AuthPrincipal principal) {
        Membership membership = memberships.findByUserIdAndTenantId(principal.userId(), principal.tenantId())
            .orElseThrow(TenantAccessDeniedException::new);
        return new MeResponse(
            principal.userId(),
            membership.getUser().getEmail(),
            membership.getTenant().getId(),
            membership.getTenant().getName(),
            membership.getRole(),
            membership.getTenant().isDemo(),
            membership.getTenant().isDemo() ? membership.getTenant().getExpiresAt() : null);
    }

    private TokenResponse issueToken(AuthPrincipal principal) {
        return TokenResponse.bearer(jwtService.issue(principal), jwtService.ttl().toSeconds());
    }
}
