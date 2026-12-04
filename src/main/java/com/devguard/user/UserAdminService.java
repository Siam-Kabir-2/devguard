package com.devguard.user;

import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!starter")
@PreAuthorize("hasRole('ADMIN')")
public class UserAdminService {

	private final UserAccountRepository users;
	private final RoleRepository roles;
	private final AccountRegistration registration;

	public UserAdminService(UserAccountRepository users, RoleRepository roles, AccountRegistration registration) {
		this.users = users;
		this.roles = roles;
		this.registration = registration;
	}

	@Transactional(readOnly = true)
	public Page<AccountResponse> list(int page, int size) {
		return users.findAll(PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 50), Sort.by("id")))
			.map(AccountResponse::from);
	}

	@Transactional(readOnly = true)
	public AccountResponse get(long id) {
		return AccountResponse.from(find(id));
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public AccountResponse create(long actorId, String email, String password, String displayName, Set<RoleCode> grants) {
		lockAdminChanges(actorId);
		return AccountResponse.from(registration.create(email, password, displayName, grants));
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public AccountResponse update(long actorId, long id, String displayName, Boolean enabled, Set<RoleCode> grants) {
		lockAdminChanges(actorId);
		return AccountResponse.from(applyUpdate(find(id), displayName, enabled, grants));
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void disable(long actorId, long id) {
		lockAdminChanges(actorId);
		applyUpdate(find(id), null, false, null);
	}

	private void lockAdminChanges(long actorId) {
		// All administrative writers acquire the seeded ADMIN row first.
		roles.lockByCode(RoleCode.ADMIN).orElseThrow(() -> new IllegalStateException("The ADMIN role is missing."));
		if (!users.existsByIdAndEnabledTrueAndRolesCode(actorId, RoleCode.ADMIN)) {
			throw new AccessDeniedException("Administrator access is required.");
		}
	}

	private UserAccount applyUpdate(UserAccount target, String displayName, Boolean enabled, Set<RoleCode> grants) {
		boolean isEnabledAdmin = target.isEnabled()
				&& target.getRoles().stream().anyMatch(role -> role.getCode() == RoleCode.ADMIN);
		boolean removesAdmin = Boolean.FALSE.equals(enabled) || grants != null && !grants.contains(RoleCode.ADMIN);
		if (isEnabledAdmin && removesAdmin && users.countEnabledWithRole(RoleCode.ADMIN) <= 1) {
			throw new AccountException(HttpStatus.CONFLICT, "LAST_ADMIN",
					"At least one enabled administrator is required.");
		}
		Set<Role> newRoles = grants == null ? null : grants.stream().map(code -> roles.findByCode(code)
			.orElseThrow(() -> new IllegalStateException("A required role is missing."))).collect(Collectors.toSet());
		target.update(displayName, enabled, newRoles, Instant.now());
		return target;
	}

	private UserAccount find(long id) {
		return users.findById(id).orElseThrow(() -> new AccountException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND",
				"The account could not be found."));
	}

	public record AccountResponse(long id, String email, String displayName, boolean enabled, Set<RoleCode> roles,
			Instant createdAt, Instant updatedAt) {

		private static AccountResponse from(UserAccount account) {
			Set<RoleCode> codes = account.getRoles().stream().map(Role::getCode).collect(Collectors.toUnmodifiableSet());
			return new AccountResponse(account.getId(), account.getEmail(), account.getDisplayName(),
					account.isEnabled(), codes, account.getCreatedAt(), account.getUpdatedAt());
		}
	}
}
