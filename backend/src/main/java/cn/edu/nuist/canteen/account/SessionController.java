package cn.edu.nuist.canteen.account;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class SessionController {

    @GetMapping("/csrf")
    CsrfResponse csrf(CsrfToken csrfToken) {
        return new CsrfResponse(csrfToken.getHeaderName(), csrfToken.getToken());
    }

    @GetMapping("/me")
    Profile profile(@AuthenticationPrincipal CanteenPrincipal principal) {
        return new Profile(principal.accountId(), principal.getUsername(), principal.role(), principal.stallId());
    }

    record CsrfResponse(String headerName, String token) {
    }

    record Profile(long id, String username, Account.Role role, Long stallId) {
    }
}
