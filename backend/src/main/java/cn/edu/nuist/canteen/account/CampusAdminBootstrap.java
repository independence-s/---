package cn.edu.nuist.canteen.account;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
class CampusAdminBootstrap implements ApplicationRunner {

    private final AccountMapper accounts;
    private final PasswordEncoder encoder;
    private final String username;
    private final String password;

    CampusAdminBootstrap(AccountMapper accounts, PasswordEncoder encoder,
                         @Value("${canteen.admin.username}") String username,
                         @Value("${canteen.admin.password}") String password) {
        this.accounts = accounts;
        this.encoder = encoder;
        this.username = username.strip();
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        if (username.isEmpty() && password.isEmpty()) return;
        String login = username.isEmpty() ? "campus-admin" : username;
        if (login.length() > 64) throw new IllegalStateException("CANTEEN_ADMIN_USERNAME exceeds 64 characters");
        if (!Account.validInitialPassword(password)) {
            throw new IllegalStateException("CANTEEN_ADMIN_PASSWORD must have at least 12 characters and at most 72 UTF-8 bytes");
        }
        var existing = accounts.findByUsername(login);
        if (existing != null) {
            requireAdministrator(existing);
            return;
        }
        try {
            accounts.insert(login, encoder.encode(password), Account.Role.ADMIN, null);
        } catch (DuplicateKeyException concurrentCreation) {
            requireAdministrator(accounts.findByUsername(login));
        }
    }

    private static void requireAdministrator(Account account) {
        if (account == null || account.role() != Account.Role.ADMIN) {
            throw new IllegalStateException("CANTEEN_ADMIN_USERNAME is already assigned to a non-admin account");
        }
    }
}
