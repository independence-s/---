package cn.edu.nuist.canteen.account;

import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface AccountMapper {

    @Select("""
            SELECT a.id, a.username, a.password_hash, a.role, a.stall_id,
                   a.enabled AND s.archived_at IS NULL AS enabled, a.session_version
            FROM accounts a LEFT JOIN stalls s ON s.id = a.stall_id
            WHERE a.username = #{username}
            """)
    Account findByUsername(String username);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM accounts a LEFT JOIN stalls s ON s.id = a.stall_id
                WHERE a.id = #{id} AND a.enabled = TRUE AND a.session_version = #{version}
                  AND s.archived_at IS NULL)
            """)
    boolean hasActiveSession(long id, long version);

    @Insert("""
            INSERT INTO accounts (username, password_hash, role, stall_id)
            SELECT #{username}, #{passwordHash}, #{role}, #{stallId,jdbcType=BIGINT}
            WHERE #{stallId,jdbcType=BIGINT} IS NULL OR EXISTS (
                SELECT 1 FROM stalls WHERE id = #{stallId,jdbcType=BIGINT} AND archived_at IS NULL)
            """)
    int insert(String username, String passwordHash, Account.Role role, Long stallId);

    @Select("""
            SELECT a.id, a.username, a.role, a.enabled AND s.archived_at IS NULL AS enabled,
                   a.stall_id, s.name AS stall_name, c.name AS canteen_name, s.floor_number,
                   s.archived_at IS NOT NULL AS stall_archived
            FROM accounts a LEFT JOIN stalls s ON s.id = a.stall_id
            LEFT JOIN canteens c ON c.id = s.canteen_id
            ORDER BY a.id
            """)
    List<ManagedAccount> findManagedAccounts();

    @Select("SELECT role FROM accounts WHERE id = #{id}")
    Account.Role findRole(long id);

    @Update("""
            UPDATE accounts a LEFT JOIN stalls s ON s.id = a.stall_id
            SET a.enabled = #{enabled}, a.session_version = a.session_version + 1
            WHERE a.id = #{id} AND a.role IN ('DINER', 'STAFF') AND a.enabled <> #{enabled}
              AND (#{enabled} = FALSE OR s.archived_at IS NULL)
            """)
    int changeEnabled(long id, boolean enabled);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM accounts a JOIN stalls s ON s.id = a.stall_id
                WHERE a.id = #{id} AND s.archived_at IS NOT NULL)
            """)
    boolean hasArchivedStall(long id);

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
                          String stallName, String canteenName, Integer floorNumber, boolean stallArchived) {
    }
}
