package cn.edu.nuist.canteen.account;

import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface AccountMapper {

    @Select("""
            SELECT id, username, password_hash, role, stall_id, enabled, session_version
            FROM accounts
            WHERE username = #{username}
            """)
    Account findByUsername(String username);

    @Select("SELECT EXISTS (SELECT 1 FROM accounts WHERE id = #{id} AND enabled = TRUE AND session_version = #{version})")
    boolean hasActiveSession(long id, long version);

    @Insert("""
            INSERT INTO accounts (username, password_hash, role, stall_id)
            SELECT #{username}, #{passwordHash}, #{role}, #{stallId,jdbcType=BIGINT}
            WHERE #{stallId,jdbcType=BIGINT} IS NULL OR EXISTS (SELECT 1 FROM stalls WHERE id = #{stallId,jdbcType=BIGINT})
            """)
    int insert(String username, String passwordHash, Account.Role role, Long stallId);

    @Select("""
            SELECT a.id, a.username, a.role, a.enabled, a.stall_id, s.name AS stall_name,
                   c.name AS canteen_name, s.floor_number
            FROM accounts a LEFT JOIN stalls s ON s.id = a.stall_id
            LEFT JOIN canteens c ON c.id = s.canteen_id
            ORDER BY a.id
            """)
    List<ManagedAccount> findManagedAccounts();

    @Select("SELECT role FROM accounts WHERE id = #{id}")
    Account.Role findRole(long id);

    @Update("""
            UPDATE accounts SET enabled = #{enabled}, session_version = session_version + 1
            WHERE id = #{id} AND role IN ('DINER', 'STAFF') AND enabled <> #{enabled}
            """)
    void changeEnabled(long id, boolean enabled);

    @Select("SELECT id, username, role, display_name, contact_info FROM accounts WHERE id = #{id}")
    AccountProfile findProfile(long id);

    @Update("""
            UPDATE accounts SET display_name = #{displayName}, contact_info = #{contactInfo,jdbcType=VARCHAR}
            WHERE id = #{id}
            """)
    void updateProfile(long id, String displayName, String contactInfo);

    record AccountProfile(long id, String username, Account.Role role, String displayName, String contactInfo) {
    }

    record ManagedAccount(long id, String username, Account.Role role, boolean enabled, Long stallId,
                          String stallName, String canteenName, Integer floorNumber) {
    }
}
