package cn.edu.nuist.canteen.account;

import java.nio.charset.StandardCharsets;

record Account(long id, String username, String passwordHash, Role role, Long stallId,
               boolean enabled, long sessionVersion) {
    enum Role {
        DINER,
        STAFF,
        ADMIN
    }

    static boolean validInitialPassword(String password) {
        return password != null && !password.isBlank() && password.length() >= 12
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
