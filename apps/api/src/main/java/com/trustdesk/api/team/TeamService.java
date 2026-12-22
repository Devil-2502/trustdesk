package com.trustdesk.api.team;

import java.util.List;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trustdesk.api.demo.DemoLimits;
import com.trustdesk.api.auth.EmailAlreadyUsedException;
import com.trustdesk.api.questionnaire.InvalidAnswerStateException;
import com.trustdesk.api.questionnaire.QuestionRepository;
import com.trustdesk.api.tenant.TenantRepository;
import com.trustdesk.api.user.Membership;
import com.trustdesk.api.user.MembershipRepository;
import com.trustdesk.api.user.Role;
import com.trustdesk.api.user.User;
import com.trustdesk.api.user.UserRepository;

/**
 * Thành viên của công ty. Bảng memberships không có tenant filter (nó chính là nơi định nghĩa tenant
 * của user), nên mọi truy vấn ở đây đều ghi rõ tenant_id.
 */
@Service
public class TeamService {

    private final MembershipRepository memberships;
    private final UserRepository users;
    private final TenantRepository tenants;
    private final QuestionRepository questions;
    private final PasswordEncoder passwordEncoder;
    private final Permissions permissions;
    private final DemoLimits demoLimits;

    public TeamService(MembershipRepository memberships, UserRepository users, TenantRepository tenants,
                       QuestionRepository questions, PasswordEncoder passwordEncoder, Permissions permissions,
                       DemoLimits demoLimits) {
        this.memberships = memberships;
        this.users = users;
        this.tenants = tenants;
        this.questions = questions;
        this.passwordEncoder = passwordEncoder;
        this.permissions = permissions;
        this.demoLimits = demoLimits;
    }

    @Transactional(readOnly = true)
    public List<MemberResponse> list() {
        var principal = permissions.principal();
        permissions.current(); // phải là thành viên mới được xem
        return memberships.findAllByTenantIdWithUser(principal.tenantId()).stream()
            .map(m -> MemberResponse.from(m, principal.userId()))
            .toList();
    }

    /** Thêm một người vào công ty. Chưa có tài khoản thì tạo mới với mật khẩu ban đầu. */
    @Transactional
    public MemberResponse add(AddMemberRequest request) {
        permissions.requireOwner();
        // Bản demo: không thêm người hay đổi vai trò (không để demo thành chỗ tạo tài khoản thật)
        demoLimits.requireNotDemo(permissions.principal().tenantId(), "Managing team members");
        var principal = permissions.principal();
        String email = User.normalizeEmail(request.email());
        User user = users.findByEmail(email).orElse(null);
        if (user == null) {
            if (request.password() == null) {
                throw new InvalidMemberException("This email has no account yet: set an initial password");
            }
            user = users.save(new User(email, passwordEncoder.encode(request.password())));
        } else if (memberships.findByUserIdAndTenantId(user.getId(), principal.tenantId()).isPresent()) {
            throw new EmailAlreadyUsedException();
        }
        Membership membership = memberships.save(
            new Membership(user, tenants.getReferenceById(principal.tenantId()), request.role()));
        return MemberResponse.from(membership, principal.userId());
    }

    @Transactional
    public MemberResponse changeRole(Long userId, ChangeRoleRequest request) {
        permissions.requireOwner();
        // Bản demo: không thêm người hay đổi vai trò (không để demo thành chỗ tạo tài khoản thật)
        demoLimits.requireNotDemo(permissions.principal().tenantId(), "Managing team members");
        var principal = permissions.principal();
        Membership membership = find(userId, principal.tenantId());
        if (membership.getRole() == Role.OWNER && request.role() != Role.OWNER) {
            requireAnotherOwner(principal.tenantId());
        }
        membership.changeRole(request.role());
        return MemberResponse.from(membership, principal.userId());
    }

    @Transactional
    public void remove(Long userId) {
        permissions.requireOwner();
        // Bản demo: không thêm người hay đổi vai trò (không để demo thành chỗ tạo tài khoản thật)
        demoLimits.requireNotDemo(permissions.principal().tenantId(), "Managing team members");
        Long tenantId = permissions.principal().tenantId();
        Membership membership = find(userId, tenantId);
        if (membership.getRole() == Role.OWNER) {
            requireAnotherOwner(tenantId);
        }
        // Câu đang giao cho người này trở về trạng thái chưa giao
        questions.unassignAll(tenantId, userId);
        memberships.delete(membership);
    }

    /** Người được giao câu hỏi phải là thành viên (không phải VIEWER) của chính tenant này. */
    @Transactional(readOnly = true)
    public void requireAssignable(Long userId) {
        Membership membership = memberships.findByUserIdAndTenantId(userId, permissions.principal().tenantId())
            .orElseThrow(() -> new InvalidMemberException("User " + userId + " is not a member of this company"));
        if (membership.getRole() == Role.VIEWER) {
            throw new InvalidMemberException("Viewers cannot be assigned questions");
        }
    }

    private Membership find(Long userId, Long tenantId) {
        return memberships.findByUserIdAndTenantId(userId, tenantId)
            .orElseThrow(() -> new MemberNotFoundException(userId));
    }

    private void requireAnotherOwner(Long tenantId) {
        if (memberships.countByTenantIdAndRole(tenantId, Role.OWNER) <= 1) {
            throw new InvalidAnswerStateException("A company must keep at least one owner");
        }
    }
}
