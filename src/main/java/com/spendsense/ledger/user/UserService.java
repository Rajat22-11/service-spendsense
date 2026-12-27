package com.spendsense.ledger.user;

import com.spendsense.ledger.category.Category;
import com.spendsense.ledger.category.CategoryRepository;
import com.spendsense.ledger.common.ConflictException;
import com.spendsense.ledger.common.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;

@Service
public class UserService {

    /** BCrypt ignores or rejects anything beyond this. */
    private static final int MAX_PASSWORD_BYTES = 72;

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
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is wrong");
        }
        user.changePasswordHash(hash(newPassword));
    }

    /** Failures are not linked to a user, so they go first, while the mailboxes still tell whose they are. */
    @Transactional
    public void delete(Long userId) {
        mailboxes.deleteFailuresOfUser(userId);
        users.deleteWithData(userId);
    }

    public Page<UserResponse> list(Pageable page) {
        return users.findAll(newestFirst(page)).map(UserResponse::from);
    }

    @Transactional
    public UserResponse setActive(Long userId, boolean active) {
        User user = find(userId);
        user.setActive(active);
        return UserResponse.from(user);
    }

    public Page<Mailbox> listMailboxes(Pageable page) {
        return mailboxes.findAll(newestFirst(page));
    }

    @Transactional
    public Mailbox mapMailbox(Long userId, String mailboxId) {
        find(userId);
        String stripped = mailboxId.strip();
        if (mailboxes.findByMailboxId(stripped).isPresent()) {
            throw new ConflictException("Mailbox is already mapped");
        }
        return mailboxes.saveAndFlush(new Mailbox(userId, stripped));
    }

    @Transactional
    public void unmapMailbox(Long id) {
        mailboxes.delete(mailboxes.findById(id).orElseThrow(NotFoundException::new));
    }

    private static PageRequest newestFirst(Pageable page) {
        return PageRequest.of(page.getPageNumber(), page.getPageSize(), Sort.by("id").descending());
    }

    private User store(String email, String passwordHash, String displayName, Role role) {
        String stripped = email.strip();
        if (users.findByEmail(stripped).isPresent()) {
            throw new ConflictException("Email is already in use");
        }
        User user = users.saveAndFlush(new User(stripped, passwordHash, displayName.strip(), role));
        categories.saveAll(Category.defaultsFor(user.getId()));
        return user;
    }

    private String hash(String password) {
        if (password == null || password.isBlank()
                || password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must have 1 to 72 bytes");
        }
        return encoder.encode(password);
    }

    private User find(Long userId) {
        return users.findById(userId).orElseThrow(NotFoundException::new);
    }
}
