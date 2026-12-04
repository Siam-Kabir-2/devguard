package com.devguard.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class AccountRegistrationTest {

	private static final String PASSWORD = "registration-test-password";

	private final UserAccountRepository users = mock(UserAccountRepository.class);
	private final RoleRepository roles = mock(RoleRepository.class);
	private final PasswordEncoder passwords = new BCryptPasswordEncoder(4);
	private final AccountRegistration registration = new AccountRegistration(users, roles, passwords);

	@Test
	void registersWithNormalizedEmailAndBcryptHashUnderSellerRole() {
		Role seller = mock(Role.class);
		when(seller.getCode()).thenReturn(RoleCode.SELLER);
		when(roles.findByCode(RoleCode.SELLER)).thenReturn(Optional.of(seller));
		when(users.saveAndFlush(any(UserAccount.class))).thenAnswer(invocation -> {
			UserAccount account = invocation.getArgument(0);
			assertThat(account.getEmail()).isEqualTo("maintainer@example.test");
			assertThat(account.getRoles()).containsExactly(seller);
			assertThat(account.passwordHash()).isNotEqualTo(PASSWORD);
			assertThat(passwords.matches(PASSWORD, account.passwordHash())).isTrue();
			ReflectionTestUtils.setField(account, "id", 17L);
			return account;
		});
		assertThat(registration.register("  Maintainer@EXAMPLE.TEST  ", PASSWORD)).isEqualTo(17L);
	}

	@Test
	void duplicateLookupUsesCanonicalEmailAndReturnsASafeConflict() {
		when(users.existsByEmail("existing@example.test")).thenReturn(true);
		assertThatThrownBy(() -> registration.register(" EXISTING@EXAMPLE.TEST ", PASSWORD))
			.isInstanceOfSatisfying(AccountException.class, failure -> {
				assertThat(failure.code()).isEqualTo("EMAIL_IN_USE");
				assertThat(failure.getMessage()).doesNotContain(PASSWORD);
			});
		verifyNoInteractions(roles);
	}

	@Test
	void invalidPasswordCannotReachDatabaseWrites() {
		assertThatThrownBy(() -> registration.register("test@example.test", "あ".repeat(25)))
			.isInstanceOfSatisfying(AccountException.class, failure -> {
				assertThat(failure.code()).isEqualTo("INVALID_PASSWORD");
				assertThat(failure.getMessage()).doesNotContain("あ");
			});
		verifyNoInteractions(users, roles);
	}

	@Test
	void acceptsAnExact72ByteUnicodePassword() {
		assertThat(PasswordRules.isValidNewPassword("あ".repeat(24))).isTrue();
		assertThat(PasswordRules.isValidNewPassword("a".repeat(72))).isTrue();
	}

	@Test
	void rejectsOversizedAndUnencodablePasswordsWithoutTruncation() {
		assertThat(PasswordRules.fitsBcrypt("あ".repeat(24) + "a")).isFalse();
		assertThat(PasswordRules.fitsBcrypt("password" + Character.MIN_HIGH_SURROGATE)).isFalse();
	}

	@Test
	void requiresAtLeastEightCharactersAndRejectsBlankPasswords() {
		assertThat(PasswordRules.isValidNewPassword("😀".repeat(7))).isFalse();
		assertThat(PasswordRules.isValidNewPassword("😀".repeat(8))).isTrue();
		assertThat(PasswordRules.isValidNewPassword(" ".repeat(8))).isFalse();
	}
}
