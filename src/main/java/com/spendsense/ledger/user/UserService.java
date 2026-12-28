package com.spendsense.ledger.user;

import com.spendsense.ledger.category.Category;
import com.spendsense.ledger.category.CategoryRepository;
import com.spendsense.ledger.common.ApiException;
import com.spendsense.ledger.common.ErrorCode;
import com.spendsense.ledger.common.Pages;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    /** BCrypt ignores or rejects anything beyond this. */
    private static final int MAX_PASSWORD_BYTES = 72;
    private static final Sort NEWEST_FIRST = Sort.by("id").descending();

    private final UserRepository users;
    private final MailboxRepository mailboxes;
    private final CategoryRepository categories;
    private final PasswordEncoder encoder;

    public UserService(UserRepository users, MailboxRepository mailboxes, CategoryRepository categories,
                       PasswordEncoder encoder) {
        this.users = users;
        this.mailboxes = mailboxes;
        this.categories = categories;
        this.encoder = encoder;
    }

    public boolean anyExist() {
        return users.count() > 0;
    }

    @Transactional
    public void createOwner(String email, String passwordHash, String mailboxId) {
        User owner = store(email, passwordHash, "Owner", Role.ADMIN);
        mailboxes.save(new Mailbox(owner.getId(), mailboxId.strip()));
    }

    @Transactional
    public User create(String email, String password, String displayName) {
        return store(email, hash(password), displayName, Role.USER);
    }

    public UserResponse profile(Long userId) {
        return UserResponse.from(find(userId));
    }

    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        User user = find(userId);
        if (!encoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ApiException(ErrorCode.WRONG_CURRENT_PASSWORD);
        }
        user.changePasswordHash(hash(newPassword));
        log.info("password changed id={}", userId);
    }

    /** Failures are not linked to a user, so they go first, while the mailboxes still tell whose they are. */
    @Transactional
    public void delete(Long userId) {
        mailboxes.deleteFailuresOfUser(userId);
        users.deleteWithData(userId);
        log.info("user deleted id={}", userId);
    }

    public Page<UserResponse> list(Pageable page) {
        return users.findAll(Pages.of(page, NEWEST_FIRST)).map(UserResponse::from);
    }

    @Transactional
    public UserResponse setActive(Long userId, boolean active) {
        User user = find(userId);
        user.setActive(active);
        log.info("user changed id={} active={}", userId, active);
        return UserResponse.from(user);
    }

    public Page<Mailbox> listMailboxes(Pageable page) {
        return mailboxes.findAll(Pages.of(page, NEWEST_FIRST));
    }

    @Transactional
    public Mailbox mapMailbox(Long userId, String mailboxId) {
        find(userId);
        String stripped = mailboxId.strip();
        if (mailboxes.findByMailboxId(stripped).isPresent()) {
            throw new ApiException(ErrorCode.MAILBOX_TAKEN);
        }
        Mailbox mailbox = mailboxes.saveAndFlush(new Mailbox(userId, stripped));
        log.info("mailbox mapped id={} userId={}", mailbox.getId(), userId);
        return mailbox;
    }

    @Transactional
    public void unmapMailbox(Long id) {
        mailboxes.delete(mailboxes.findById(id).orElseThrow(ApiException::notFound));
        log.info("mailbox unmapped id={}", id);
    }

    private User store(String email, String passwordHash, String displayName, Role role) {
        String stripped = email.strip();
        if (users.findByEmail(stripped).isPresent()) {
            throw new ApiException(ErrorCode.EMAIL_TAKEN);
        }
        User user = users.saveAndFlush(new User(stripped, passwordHash, displayName.strip(), role));
        categories.saveAll(Category.defaultsFor(user.getId()));
        log.info("user created id={} role={}", user.getId(), role);
        return user;
    }

    private String hash(String password) {
        if (password == null || password.isBlank()
                || password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ApiException(ErrorCode.INVALID_PASSWORD);
        }
        return encoder.encode(password);
    }

    private User find(Long userId) {
        return users.findById(userId).orElseThrow(ApiException::notFound);
    }
}
