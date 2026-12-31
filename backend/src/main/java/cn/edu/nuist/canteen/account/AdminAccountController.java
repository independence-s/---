package cn.edu.nuist.canteen.account;

import java.util.List;

import cn.edu.nuist.canteen.account.Account.Role;
import cn.edu.nuist.canteen.account.AccountMapper.ManagedAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/accounts")
class AdminAccountController {

    private final AccountMapper accounts;
    private final PasswordEncoder encoder;

    AdminAccountController(AccountMapper accounts, PasswordEncoder encoder) {
        this.accounts = accounts;
        this.encoder = encoder;
    }

    @GetMapping
    List<ManagedAccount> list() {
        return accounts.findManagedAccounts();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    void create(@Valid @RequestBody AccountInput input) {
        if (input.role() == Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "管理台可以开通师生和商家账号");
        }
        if ((input.role() == Role.STAFF) != (input.stallId() != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "商家账号必须绑定商家，师生账号无需绑定");
        }
        if (!Account.validInitialPassword(input.password())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "初始密码至少 12 个字符，最多 72 个 UTF-8 字节");
        }
        try {
            if (accounts.insert(input.username(), encoder.encode(input.password()), input.role(), input.stallId()) == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商家不存在");
            }
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "登录账号已存在");
        }
    }

    @PatchMapping("/{id}/enabled")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeEnabled(@PathVariable long id, @Valid @RequestBody EnabledInput input) {
        Role role = accounts.findRole(id);
        if (role == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "账号不存在");
        if (role == Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "此处仅维护师生和商家账号");
        }
        if (accounts.changeEnabled(id, input.enabled()) == 0 && input.enabled() && accounts.hasArchivedStall(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该账号关联的商家已删除，无法恢复使用。");
        }
    }

    record AccountInput(@NotBlank @Size(max = 64) String username, @NotBlank @Size(max = 72) String password,
                        @NotNull Role role, @Positive Long stallId) {
        AccountInput {
            if (username != null) username = username.strip();
        }
    }

    record EnabledInput(@NotNull Boolean enabled) {
    }
}
