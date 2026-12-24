package cn.edu.nuist.canteen.account;

record Account(long id, String username, String passwordHash, Role role, Long stallId) {
    enum Role {
        DINER,
        STAFF,
        ADMIN
    }
}
