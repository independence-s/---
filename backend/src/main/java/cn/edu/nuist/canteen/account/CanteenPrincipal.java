package cn.edu.nuist.canteen.account;

import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.User;

public final class CanteenPrincipal extends User {

    private final long accountId;
    private final Account.Role role;
    private final Long stallId;
    private final long sessionVersion;

    CanteenPrincipal(Account account) {
        super(account.username(), account.passwordHash(), account.enabled(), true, true, true,
                AuthorityUtils.createAuthorityList("ROLE_" + account.role().name()));
        this.accountId = account.id();
        this.role = account.role();
        this.stallId = account.stallId();
        this.sessionVersion = account.sessionVersion();
    }

    public long accountId() {
        return accountId;
    }

    Account.Role role() {
        return role;
    }

    public Long stallId() {
        return stallId;
    }

    long sessionVersion() {
        return sessionVersion;
    }
}
