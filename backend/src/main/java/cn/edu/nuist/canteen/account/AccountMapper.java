package cn.edu.nuist.canteen.account;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
interface AccountMapper {

    @Select("""
            SELECT id, username, password_hash, role, stall_id
            FROM accounts
            WHERE username = #{username}
            """)
    Account findByUsername(String username);
}
