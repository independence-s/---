package cn.edu.nuist.canteen.account;

import cn.edu.nuist.canteen.account.AccountMapper.AccountProfile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
class SessionController {

    private final AccountMapper accounts;

    SessionController(AccountMapper accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/csrf")
    CsrfResponse csrf(CsrfToken csrfToken) {
        return new CsrfResponse(csrfToken.getHeaderName(), csrfToken.getToken());
    }

    @GetMapping("/me")
    Profile profile(@AuthenticationPrincipal CanteenPrincipal principal) {
        return new Profile(principal.accountId(), principal.getUsername(), principal.role(), principal.stallId());
    }

    @GetMapping("/profile")
    AccountProfile accountProfile(@AuthenticationPrincipal CanteenPrincipal principal) {
        return requireProfile(principal.accountId());
    }

    @PutMapping("/profile")
    AccountProfile updateProfile(@AuthenticationPrincipal CanteenPrincipal principal,
                                 @Valid @RequestBody ProfileInput input) {
        accounts.updateProfile(principal.accountId(), input.displayName(), input.contactInfo());
        return requireProfile(principal.accountId());
    }

    private AccountProfile requireProfile(long accountId) {
        var profile = accounts.findProfile(accountId);
        if (profile == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "账号不存在");
        return profile;
    }

    record ProfileInput(@NotBlank @Size(max = 40) String displayName, @Size(max = 80) String contactInfo) {
        ProfileInput {
            if (displayName != null) displayName = displayName.strip();
            contactInfo = contactInfo == null || contactInfo.isBlank() ? null : contactInfo.strip();
        }
    }

    record CsrfResponse(String headerName, String token) {
    }

    record Profile(long id, String username, Account.Role role, Long stallId) {
    }
}
