package com.das.school;

import static com.das.ApiErrors.*;
import java.util.List;
import java.util.Set;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.das.auth.Access;
import com.das.auth.SecurityConfig;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/accounts")
@PreAuthorize("hasRole('ADMIN')")
class AccountController {
    private final JdbcClient db;
    private final Access access;
    private final PasswordEncoder encoder;

    AccountController(JdbcClient db,Access access,PasswordEncoder encoder) {
        this.db=db;
        this.access=access;
        this.encoder=encoder;
    }

    record Input(@Pattern(regexp="[A-Za-z0-9_.@-]{2,100}") @NotBlank String username,
                 @Size(max=72) String password,
                 @Pattern(regexp="ADMIN|INSTRUCTOR|VIEWER") @NotBlank String role,
                 @NotNull Set<@NotNull @Positive Long> classIds) {}
    record Account(String id,String username,String role,boolean self,List<Long> classIds) {}

    @GetMapping
    List<Account> list() {
        return db.sql("""
            select a.username id,a.login_name username,a.authority role,a.username=? self,
                array(select ac.class_id from account_classes ac join classes c on c.id=ac.class_id
                    where ac.username=a.username and c.archived_at is null order by ac.class_id) class_ids
            from accounts a where a.retired_at is null order by a.login_name
            """).param(access.username()).query((rs,n)->new Account(rs.getString("id"),rs.getString("username"),
                rs.getString("role"),rs.getBoolean("self"),List.of((Long[])rs.getArray("class_ids").getArray()))).list();
    }

    @PostMapping
    @Transactional
    void add(@RequestBody @Valid Input input) {
        var hash=encode(input.password());
        lockAccountAdministration();
        validateClasses(input);
        requireAvailableLogin(input.username(),null);
        db.sql("insert into accounts(username,login_name,password_hash,authority) values (?,?,?,?)")
            .params(input.username(),input.username(),hash,input.role()).update();
        replaceClasses(input.username(),input.classIds());
        access.audit(null,"ACCOUNT_CREATED",input.username());
    }

    @PutMapping("/{id}")
    @Transactional
    void update(@PathVariable String id,@RequestBody @Valid Input input) {
        String hash=input.password()==null || input.password().isEmpty()?null:encode(input.password());
        lockAccountAdministration();
        requireActive(id);
        if (id.equals(access.username()) && !"ADMIN".equals(input.role())) {
            throw conflict("ログイン中の管理者自身の権限は変更できません。");
        }
        validateClasses(input);
        requireAvailableLogin(input.username(),id);
        db.sql("""
            update accounts set login_name=?, authority=?,password_hash=coalesce(?,password_hash),auth_version=auth_version+1
            where username=?
            """).params(input.username(),input.role(),hash,id).update();
        replaceClasses(id,input.classIds());
        access.audit(null,"ACCOUNT_UPDATED",input.username());
    }

    @DeleteMapping("/{id}")
    @Transactional
    void retire(@PathVariable String id) {
        lockAccountAdministration();
        String login=requireActive(id);
        if (id.equals(access.username())) throw conflict("ログイン中の管理者アカウントは削除できません。");
        db.sql("update accounts set retired_at=now(),auth_version=auth_version+1 where username=?").param(id).update();
        access.audit(null,"ACCOUNT_RETIRED",login);
    }

    private void lockAccountAdministration() {
        db.sql("lock table accounts in share row exclusive mode").update();
        if (!db.sql("select exists(select 1 from accounts where username=? and authority='ADMIN' and retired_at is null)")
                .param(access.username()).query(Boolean.class).single()) {
            throw new AccessDeniedException("管理者の権限が必要です。");
        }
    }

    private String requireActive(String id) {
        return db.sql("select login_name from accounts where username=? and retired_at is null").param(id).query(String.class).optional()
            .orElseThrow(()->missing("アカウントが見つかりません。"));
    }

    private String encode(String password) {
        if (password==null || password.isBlank()) throw invalid("パスワードを入力してください。");
        SecurityConfig.validatePassword(password);
        return encoder.encode(password);
    }

    private void requireAvailableLogin(String username,String id) {
        if (db.sql("""
            select exists(select 1 from accounts where (login_name=:name or username=:name)
                and username is distinct from cast(:id as varchar))
            """).param("name",username).param("id",id).query(Boolean.class).single()) {
            throw conflict("このユーザー名は登録済み、または過去の登録で使用されています。");
        }
    }

    private void validateClasses(Input input) {
        if (input.role().equals("INSTRUCTOR") && input.classIds().isEmpty()) {
            throw invalid("講師アカウントには担当クラスを1つ以上選択してください。");
        }
        if (!input.classIds().isEmpty() && db.sql("select id from classes where archived_at is null and id in (:ids) order by id for share")
                .param("ids",input.classIds()).query(Long.class).list().size()!=input.classIds().size()) {
            throw invalid("担当クラスの選択を確認してください。");
        }
    }

    private void replaceClasses(String id,Set<Long> classes) {
        db.sql("""
            delete from account_classes ac using classes c where ac.username=? and c.id=ac.class_id and c.archived_at is null
            """).param(id).update();
        for (long classId:classes) db.sql("insert into account_classes values (?,?)").params(id,classId).update();
    }
}
