package cn.edu.nuist.canteen.account;

import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.User;

public final class CanteenPrincipal extends User {

    private final long accountId;
    private final String role;
    private final Long stallId;

    CanteenPrincipal(AccountMapper.StoredAccount account) {
        super(account.username(), account.passwordHash(),
                AuthorityUtils.createAuthorityList("ROLE_" + account.role()));
        this.accountId = account.id();
        this.role = account.role();
        this.stallId = account.stallId();
    }

    public long accountId() {
        return accountId;
    }

    public String role() {
        return role;
    }

    public Long stallId() {
        return stallId;
    }
}
