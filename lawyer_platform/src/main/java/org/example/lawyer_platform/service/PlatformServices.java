package org.example.lawyer_platform.service;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.example.lawyer_platform.domain.*;
import org.example.lawyer_platform.repository.*;
import org.example.lawyer_platform.security.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.*;

record AuthTokens(String accessToken, String refreshToken) {}
record ZoomMeeting(String id, String joinUrl) {}
record LawyerStatsFilter(LocalDate from, LocalDate to) {
    public static Builder builder() {
        return new Builder();
    }
    public static class Builder {
        private LocalDate from;
        private LocalDate to;
        public Builder from(LocalDate from) { this.from = from; return this; }
        public Builder to(LocalDate to) { this.to = to; return this; }
        public LawyerStatsFilter build() { return new LawyerStatsFilter(from, to); }
    }
}
record UserBriefDto(UUID id, String email, String fullName) {}
record SlotDto(UUID id, UUID lawyerId, LocalDateTime startAt, LocalDateTime endAt, boolean booked) {}
record BookingDto(UUID id, UUID clientId, UUID lawyerId, UUID slotId, String questionSummary, String zoomMeetingId,
                  String zoomJoinUrl, LocalDateTime createdAt, ConsultationStatus status, LocalDateTime cancelledAt) {}
record ReviewDto(UUID id, UUID clientId, UUID lawyerId, int rating, String comment, LocalDateTime createdAt) {}
record QuestionDto(UUID id, UUID authorId, String title, String body, LocalDateTime createdAt) {}
record AnswerDto(UUID id, UUID questionId, UUID lawyerId, String body, LocalDateTime createdAt) {}

interface SlotGenerationStrategy {
    List<ConsultationSlot> generate(UserAccount lawyer, List<AvailabilityPeriod> periods, LocalDate from, LocalDate to);
}

@Component
class ThirtyMinuteSlotStrategy implements SlotGenerationStrategy {
    @Override
    public List<ConsultationSlot> generate(UserAccount lawyer, List<AvailabilityPeriod> periods, LocalDate from, LocalDate to) {
        List<ConsultationSlot> slots = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            DayOfWeek day = date.getDayOfWeek();
            for (AvailabilityPeriod period : periods) {
                if (period.getDayOfWeek() != day) {
                    continue;
                }
                LocalTime start = period.getFromTime();
                while (!start.plusMinutes(30).isAfter(period.getToTime())) {
                    ConsultationSlot slot = new ConsultationSlot();
                    slot.setLawyer(lawyer);
                    slot.setStartAt(LocalDateTime.of(date, start));
                    slot.setEndAt(LocalDateTime.of(date, start.plusMinutes(30)));
                    slot.setBooked(false);
                    slots.add(slot);
                    start = start.plusMinutes(30);
                }
            }
        }
        return slots;
    }
}

interface BookingObserver {
    void onBooked(ConsultationBooking booking);
}

@Component
class BookingObservers {
    private final List<BookingObserver> observers;
    BookingObservers(List<BookingObserver> observers) { this.observers = observers; }
    void notifyBooked(ConsultationBooking booking) { observers.forEach(o -> o.onBooked(booking)); }
}

interface NotificationService {
    void send(String to, String subject, String text);
}

@Component
class GmailNotificationService implements NotificationService {
    private static final String GMAIL_SCOPE = "https://www.googleapis.com/auth/gmail.send";
    private final String serviceAccountPath;
    private final String delegatedUser;
    private final WebClient webClient;

    GmailNotificationService(@Value("${app.integration.gmail.service-account-key-path:}") String serviceAccountPath,
                             @Value("${app.integration.gmail.delegated-user:}") String delegatedUser,
                             @Value("${app.integration.gmail.base-url}") String baseUrl) {
        this.serviceAccountPath = serviceAccountPath;
        this.delegatedUser = delegatedUser;
        this.webClient = WebClient.builder().baseUrl(baseUrl).build();
    }

    @Override
    public void send(String to, String subject, String text) {
        if (serviceAccountPath == null || serviceAccountPath.isBlank() || delegatedUser == null || delegatedUser.isBlank()) {
            return;
        }
        try {
            String mime = "To: " + to + "\r\n"
                    + "Subject: " + subject + "\r\n"
                    + "Content-Type: text/plain; charset=UTF-8\r\n\r\n"
                    + text;

            String token = accessToken();
            webClient.post()
                    .uri("/gmail/v1/users/me/messages/send")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(Map.of(
                            "raw",
                            Base64.getUrlEncoder().withoutPadding().encodeToString(mime.getBytes(StandardCharsets.UTF_8))
                    ))
                    .retrieve()
                    .toBodilessEntity()
                    .block();
        } catch (Exception ignored) {
        }
    }

    private String accessToken() throws IOException {
        try (InputStream inputStream = Files.newInputStream(Path.of(serviceAccountPath))) {
            ServiceAccountCredentials credentials = (ServiceAccountCredentials) ServiceAccountCredentials.fromStream(inputStream);
            GoogleCredentials scoped = credentials
                    .createScoped(List.of(GMAIL_SCOPE))
                    .createDelegated(delegatedUser);
            scoped.refreshIfExpired();
            return scoped.getAccessToken().getTokenValue();
        }
    }
}

class LoggingNotificationDecorator implements NotificationService {
    private final NotificationService delegate;
    LoggingNotificationDecorator(NotificationService delegate) { this.delegate = delegate; }
    @Override
    public void send(String to, String subject, String text) { delegate.send(to, subject, text); }
}

interface VideoMeetingClient {
    ZoomMeeting createMeeting(String topic, LocalDateTime startAt);
}

@Component
class ZoomMeetingClient implements VideoMeetingClient {
    private final WebClient webClient;
    private final String token;
    ZoomMeetingClient(@Value("${app.integration.zoom.base-url}") String baseUrl,
                      @Value("${app.integration.zoom.jwt-token}") String token) {
        this.webClient = WebClient.builder().baseUrl(baseUrl).build();
        this.token = token;
    }

    @Override
    public ZoomMeeting createMeeting(String topic, LocalDateTime startAt) {
        Map<String, Object> response = webClient.post().uri("/users/me/meetings")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("topic", topic, "type", 2, "start_time", startAt.toString()))
                .retrieve()
                .bodyToMono(Map.class)
                .onErrorReturn(Map.of("id", "local-dev", "join_url", "https://zoom.local/join"))
                .block();
        return new ZoomMeeting(String.valueOf(response.get("id")), String.valueOf(response.get("join_url")));
    }
}

@Component
class VideoMeetingClientFactory {
    private final ZoomMeetingClient zoomMeetingClient;
    VideoMeetingClientFactory(ZoomMeetingClient zoomMeetingClient) { this.zoomMeetingClient = zoomMeetingClient; }
    VideoMeetingClient zoom() { return zoomMeetingClient; }
}

@Service
@Transactional
class AuthService {
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final EmailVerificationCodeRepository emailVerificationCodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;
    private final NotificationService notificationService;
    @Value("${app.security.jwt.refresh-expiration-days}") private long refreshDays;

    AuthService(UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                EmailVerificationCodeRepository emailVerificationCodeRepository, PasswordEncoder passwordEncoder,
                JwtService jwtService, AuthenticationManager authenticationManager, GmailNotificationService notificationService) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.emailVerificationCodeRepository = emailVerificationCodeRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.authenticationManager = authenticationManager;
        this.notificationService = new LoggingNotificationDecorator(notificationService);
    }

    public void registerUser(String email, String password, String fullName) {
        if (userRepository.findByEmail(email).isPresent()) throw new IllegalArgumentException("Email already exists");
        UserAccount user = new UserAccount();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setFullName(fullName);
        user.getRoles().add(RoleType.ROLE_USER);
        userRepository.save(user);
        sendVerificationCode(user);
    }

    public void registerLawyer(String email, String password, String fullName, byte[] passportPhoto, byte[] diplomaPhoto,
                               byte[] lawyerCertificatePhoto) {
        if (userRepository.findByEmail(email).isPresent()) throw new IllegalArgumentException("Email already exists");
        if (passportPhoto == null || diplomaPhoto == null || lawyerCertificatePhoto == null) {
            throw new IllegalArgumentException("Lawyer photos are required");
        }
        UserAccount user = new UserAccount();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setFullName(fullName);
        user.getRoles().add(RoleType.ROLE_LAWYER);
        user.setStatus(UserStatus.LAWYER_PENDING_MODERATION);
        user.setPassportPhoto(passportPhoto);
        user.setDiplomaPhoto(diplomaPhoto);
        user.setLawyerCertificatePhoto(lawyerCertificatePhoto);
        userRepository.save(user);
        sendVerificationCode(user);
    }

    public void verifyEmail(String email, String code) {
        EmailVerificationCode verificationCode = emailVerificationCodeRepository
                .findByUserEmailAndCodeAndUsedFalse(email, code)
                .filter(c -> c.getExpiresAt().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> new IllegalArgumentException("Verification code invalid or expired"));
        UserAccount user = verificationCode.getUser();
        user.setEmailVerified(true);
        verificationCode.setUsed(true);
        userRepository.save(user);
        emailVerificationCodeRepository.save(verificationCode);
    }

    public void resendVerificationCode(String email) {
        UserAccount user = userRepository.findByEmail(email).orElseThrow(() -> new IllegalArgumentException("User not found"));
        if (user.isEmailVerified()) {
            return;
        }
        sendVerificationCode(user);
    }

    public AuthTokens login(String email, String password) {
        authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(email, password));
        UserAccount user = userRepository.findByEmail(email).orElseThrow();
        if (!user.isEmailVerified()) {
            throw new IllegalArgumentException("Email is not verified");
        }
        String access = jwtService.generateAccessToken(email, user.getRoles());
        RefreshToken rt = new RefreshToken();
        rt.setUser(user);
        rt.setToken(UUID.randomUUID().toString());
        rt.setExpiresAt(LocalDateTime.now().plusDays(refreshDays));
        rt.setRevoked(false);
        refreshTokenRepository.save(rt);
        return new AuthTokens(access, rt.getToken());
    }

    public AuthTokens refresh(String refreshToken) {
        RefreshToken token = refreshTokenRepository.findByTokenAndRevokedFalse(refreshToken)
                .filter(t -> t.getExpiresAt().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> new IllegalArgumentException("Refresh token invalid"));
        String access = jwtService.generateAccessToken(token.getUser().getEmail(), token.getUser().getRoles());
        return new AuthTokens(access, token.getToken());
    }

    private void sendVerificationCode(UserAccount user) {
        String code = String.format("%06d", new Random().nextInt(1_000_000));
        EmailVerificationCode item = new EmailVerificationCode();
        item.setUser(user);
        item.setCode(code);
        item.setExpiresAt(LocalDateTime.now().plusMinutes(15));
        emailVerificationCodeRepository.save(item);
        notificationService.send(
                user.getEmail(),
                "Подтверждение электронной почты",
                "Ваш код подтверждения: " + code + ". Код действует 15 минут."
        );
    }
}

@Service
@Transactional
public class PlatformServices {
    private final UserRepository userRepository;
    private final AvailabilityPeriodRepository availabilityRepo;
    private final ConsultationSlotRepository slotRepo;
    private final ConsultationBookingRepository bookingRepo;
    private final ReviewRepository reviewRepo;
    private final ForumQuestionRepository questionRepo;
    private final ForumAnswerRepository answerRepo;
    private final RefreshTokenRepository refreshTokenRepository;
    private final EmailVerificationCodeRepository emailVerificationCodeRepository;
    private final SlotGenerationStrategy slotStrategy;
    private final VideoMeetingClientFactory meetingFactory;
    private final BookingObservers bookingObservers;
    private final NotificationService notificationService;

    public PlatformServices(UserRepository userRepository, AvailabilityPeriodRepository availabilityRepo,
                            ConsultationSlotRepository slotRepo, ConsultationBookingRepository bookingRepo,
                            ReviewRepository reviewRepo, ForumQuestionRepository questionRepo,
                            ForumAnswerRepository answerRepo, RefreshTokenRepository refreshTokenRepository,
                            EmailVerificationCodeRepository emailVerificationCodeRepository,
                            SlotGenerationStrategy slotStrategy, VideoMeetingClientFactory meetingFactory,
                            BookingObservers bookingObservers, GmailNotificationService notificationService) {
        this.userRepository = userRepository;
        this.availabilityRepo = availabilityRepo;
        this.slotRepo = slotRepo;
        this.bookingRepo = bookingRepo;
        this.reviewRepo = reviewRepo;
        this.questionRepo = questionRepo;
        this.answerRepo = answerRepo;
        this.refreshTokenRepository = refreshTokenRepository;
        this.emailVerificationCodeRepository = emailVerificationCodeRepository;
        this.slotStrategy = slotStrategy;
        this.meetingFactory = meetingFactory;
        this.bookingObservers = bookingObservers;
        this.notificationService = new LoggingNotificationDecorator(notificationService);
    }

    public UserAccount currentUser(Authentication auth) {
        return userRepository.findByEmail(auth.getName()).orElseThrow();
    }

    public Page<UserBriefDto> searchLawyers(Pageable pageable) {
        return userRepository.findByRolesContainsAndStatus(RoleType.ROLE_LAWYER, UserStatus.ACTIVE, pageable)
                .map(u -> new UserBriefDto(u.getId(), u.getEmail(), u.getFullName()));
    }

    public List<SlotDto> updateAvailabilityAndRebuildSlots(UUID lawyerId, List<AvailabilityPeriod> periods, LocalDate from, LocalDate to) {
        UserAccount lawyer = userRepository.findById(lawyerId).orElseThrow();
        if (!lawyer.getRoles().contains(RoleType.ROLE_LAWYER)) throw new IllegalArgumentException("Not a lawyer");
        availabilityRepo.deleteByLawyerId(lawyerId);
        periods.forEach(p -> p.setLawyer(lawyer));
        availabilityRepo.saveAll(periods);
        List<ConsultationSlot> generated = slotStrategy.generate(lawyer, periods, from, to);
        return slotRepo.saveAll(generated).stream().map(this::toSlotDto).toList();
    }

    public Page<SlotDto> availableSlots(UUID lawyerId, Pageable pageable) {
        return slotRepo.findByLawyerIdAndBookedFalse(lawyerId, pageable).map(this::toSlotDto);
    }

    public BookingDto book(UUID slotId, UserAccount client, String summary) {
        ConsultationSlot slot = slotRepo.findById(slotId).orElseThrow();
        if (slot.isBooked()) throw new IllegalArgumentException("Slot already booked");
        ZoomMeeting meeting = meetingFactory.zoom().createMeeting("Consultation: " + summary, slot.getStartAt());
        slot.setBooked(true);
        ConsultationBooking booking = new ConsultationBooking();
        booking.setClient(client);
        booking.setLawyer(slot.getLawyer());
        booking.setSlot(slot);
        booking.setQuestionSummary(summary);
        booking.setZoomMeetingId(meeting.id());
        booking.setZoomJoinUrl(meeting.joinUrl());
        slotRepo.save(slot);
        ConsultationBooking saved = bookingRepo.save(booking);
        bookingObservers.notifyBooked(saved);
        return toBookingDto(saved);
    }

    public BookingDto cancelBooking(UUID bookingId, UserAccount actor) {
        ConsultationBooking booking = bookingRepo.findById(bookingId).orElseThrow();
        boolean canCancel = booking.getClient().getId().equals(actor.getId())
                || booking.getLawyer().getId().equals(actor.getId())
                || actor.getRoles().contains(RoleType.ROLE_ADMIN);
        if (!canCancel) throw new SecurityException("Not enough rights to cancel");
        if (booking.getStatus() == ConsultationStatus.CANCELLED) return toBookingDto(booking);
        booking.setStatus(ConsultationStatus.CANCELLED);
        booking.setCancelledAt(LocalDateTime.now());
        ConsultationSlot slot = booking.getSlot();
        slot.setBooked(false);
        slotRepo.save(slot);
        return toBookingDto(bookingRepo.save(booking));
    }

    public ReviewDto review(UserAccount client, UUID lawyerId, int rating, String comment) {
        UserAccount lawyer = userRepository.findById(lawyerId).orElseThrow();
        LawyerReview review = new LawyerReview();
        review.setClient(client);
        review.setLawyer(lawyer);
        review.setRating(rating);
        review.setComment(comment);
        LawyerReview saved = reviewRepo.save(review);
        return new ReviewDto(saved.getId(), saved.getClient().getId(), saved.getLawyer().getId(), saved.getRating(), saved.getComment(), saved.getCreatedAt());
    }

    public QuestionDto askQuestion(UserAccount author, String title, String body) {
        ForumQuestion q = new ForumQuestion();
        q.setAuthor(author);
        q.setTitle(title);
        q.setBody(body);
        ForumQuestion saved = questionRepo.save(q);
        return new QuestionDto(saved.getId(), saved.getAuthor().getId(), saved.getTitle(), saved.getBody(), saved.getCreatedAt());
    }

    public AnswerDto answerQuestion(UserAccount lawyer, UUID questionId, String body) {
        ForumQuestion q = questionRepo.findById(questionId).orElseThrow();
        ForumAnswer a = new ForumAnswer();
        a.setQuestion(q);
        a.setLawyer(lawyer);
        a.setBody(body);
        ForumAnswer saved = answerRepo.save(a);
        return new AnswerDto(saved.getId(), saved.getQuestion().getId(), saved.getLawyer().getId(), saved.getBody(), saved.getCreatedAt());
    }

    public byte[] lawyerStatsPdf(UUID lawyerId, LawyerStatsFilter filter) {
        LocalDate from = Optional.ofNullable(filter.from()).orElse(LocalDate.now().minusMonths(1));
        LocalDate to = Optional.ofNullable(filter.to()).orElse(LocalDate.now());
        List<ConsultationBooking> bookings = bookingRepo.findByLawyerIdAndSlotStartAtBetween(
                lawyerId, from.atStartOfDay(), to.plusDays(1).atStartOfDay()
        );
        long cancelled = bookings.stream().filter(b -> b.getStatus() == ConsultationStatus.CANCELLED).count();
        double avg = reviewRepo.findByLawyerId(lawyerId).stream().mapToInt(LawyerReview::getRating).average().orElse(0.0);
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            try (PDPageContentStream cs = new PDPageContentStream(doc, doc.getPage(0))) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(40, 750);
                cs.showText("Lawyer statistics");
                cs.newLineAtOffset(0, -20);
                cs.showText("Period: " + from + " - " + to);
                cs.newLineAtOffset(0, -20);
                cs.showText("Consultations: " + bookings.size());
                cs.newLineAtOffset(0, -20);
                cs.showText("Cancelled: " + cancelled);
                cs.newLineAtOffset(0, -20);
                cs.showText("Average rating: " + avg);
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot build pdf");
        }
    }

    public void deleteUserByAdmin(UUID userId) {
        UserAccount user = userRepository.findById(userId).orElseThrow();
        reviewRepo.deleteByClientId(userId);
        reviewRepo.deleteByLawyerId(userId);
        bookingRepo.deleteByClientId(userId);
        bookingRepo.deleteByLawyerId(userId);
        answerRepo.deleteByLawyerId(userId);
        questionRepo.deleteByAuthorId(userId);
        availabilityRepo.deleteByLawyerId(userId);
        slotRepo.deleteByLawyerId(userId);
        refreshTokenRepository.deleteByUserId(userId);
        emailVerificationCodeRepository.deleteByUserId(userId);
        userRepository.delete(user);
    }

    @Scheduled(cron = "0 */10 * * * *")
    public void sendReminders() {
        LocalDateTime from = LocalDateTime.now().plusHours(1).minusMinutes(5);
        LocalDateTime to = LocalDateTime.now().plusHours(1).plusMinutes(5);
        bookingRepo.findBySlotStartAtBetweenAndSlotBookedTrue(from, to).stream()
                .filter(b -> b.getStatus() == ConsultationStatus.BOOKED)
                .forEach(b -> notificationService.send(
                        b.getClient().getEmail(),
                        "Напоминание о консультации",
                        "Через час консультация с юристом. Ссылка: " + b.getZoomJoinUrl()
                ));
    }

    private SlotDto toSlotDto(ConsultationSlot slot) {
        return new SlotDto(slot.getId(), slot.getLawyer().getId(), slot.getStartAt(), slot.getEndAt(), slot.isBooked());
    }

    private BookingDto toBookingDto(ConsultationBooking booking) {
        return new BookingDto(
                booking.getId(),
                booking.getClient().getId(),
                booking.getLawyer().getId(),
                booking.getSlot().getId(),
                booking.getQuestionSummary(),
                booking.getZoomMeetingId(),
                booking.getZoomJoinUrl(),
                booking.getCreatedAt(),
                booking.getStatus(),
                booking.getCancelledAt()
        );
    }
}

@Component
class BookingMailObserver implements BookingObserver {
    private final NotificationService notificationService;
    BookingMailObserver(GmailNotificationService notificationService) {
        this.notificationService = new LoggingNotificationDecorator(notificationService);
    }
    @Override
    public void onBooked(ConsultationBooking booking) {
        notificationService.send(
                booking.getClient().getEmail(),
                "Консультация забронирована",
                "Ссылка на встречу: " + booking.getZoomJoinUrl()
        );
    }
}
