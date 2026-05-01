package org.example.lawyer_platform.service;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.example.lawyer_platform.common.PageResponse;
import org.example.lawyer_platform.domain.AvailabilityPeriod;
import org.example.lawyer_platform.domain.RoleType;
import org.example.lawyer_platform.domain.UserAccount;
import org.example.lawyer_platform.domain.UserStatus;
import org.example.lawyer_platform.repository.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class ApiController {
    private final AuthService authService;
    private final PlatformServices platformServices;
    private final UserRepository userRepository;

    public ApiController(AuthService authService, PlatformServices platformServices, UserRepository userRepository) {
        this.authService = authService;
        this.platformServices = platformServices;
        this.userRepository = userRepository;
    }

    @PostMapping("/auth/register/user")
    public Map<String, String> registerUser(@RequestBody @Valid UserRegisterRequest request) {
        authService.registerUser(request.email(), request.password(), request.fullName());
        return Map.of("status", "ok");
    }

    @PostMapping(path = "/auth/register/lawyer", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, String> registerLawyer(@RequestPart("email") @Email String email,
                                              @RequestPart("password") @NotBlank String password,
                                              @RequestPart("fullName") @NotBlank String fullName,
                                              @RequestPart("passportPhoto") MultipartFile passportPhoto,
                                              @RequestPart("diplomaPhoto") MultipartFile diplomaPhoto,
                                              @RequestPart("lawyerCertificatePhoto") MultipartFile lawyerCertificatePhoto) throws IOException {
        authService.registerLawyer(email, password, fullName,
                passportPhoto.getBytes(), diplomaPhoto.getBytes(), lawyerCertificatePhoto.getBytes());
        return Map.of("status", "ok");
    }

    @PostMapping("/auth/login")
    public AuthTokens login(@RequestBody @Valid LoginRequest request) {
        return authService.login(request.email(), request.password());
    }

    @PostMapping("/auth/verify-email")
    public Map<String, String> verifyEmail(@RequestBody @Valid VerifyEmailRequest request) {
        authService.verifyEmail(request.email(), request.code());
        return Map.of("status", "verified");
    }

    @PostMapping("/auth/resend-verification-code")
    public Map<String, String> resendVerificationCode(@RequestBody @Valid ResendVerificationCodeRequest request) {
        authService.resendVerificationCode(request.email());
        return Map.of("status", "sent");
    }

    @PostMapping("/auth/refresh")
    public AuthTokens refresh(@RequestBody RefreshRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @GetMapping("/lawyers")
    public PageResponse<UserBriefDto> lawyers(@RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "10") int size) {
        return PageResponse.from(platformServices.searchLawyers(PageRequest.of(page, size)));
    }

    @PostMapping("/lawyers/me/availability")
    @PreAuthorize("hasRole('LAWYER')")
    public List<SlotDto> updateAvailability(Authentication auth, @RequestBody @Valid AvailabilityRequest request) {
        UserAccount lawyer = platformServices.currentUser(auth);
        List<AvailabilityPeriod> periods = request.periods().stream().map(p -> {
            AvailabilityPeriod item = new AvailabilityPeriod();
            item.setDayOfWeek(p.dayOfWeek());
            item.setFromTime(p.fromTime());
            item.setToTime(p.toTime());
            return item;
        }).toList();
        return platformServices.updateAvailabilityAndRebuildSlots(lawyer.getId(), periods, request.fromDate(), request.toDate());
    }

    @GetMapping("/lawyers/{lawyerId}/slots")
    public PageResponse<SlotDto> slots(@PathVariable UUID lawyerId,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "10") int size) {
        return PageResponse.from(platformServices.availableSlots(lawyerId, PageRequest.of(page, size)));
    }

    @PostMapping("/consultations/book")
    @PreAuthorize("hasRole('USER')")
    public BookingDto book(Authentication auth, @RequestBody @Valid BookRequest request) {
        return platformServices.book(request.slotId(), platformServices.currentUser(auth), request.questionSummary());
    }

    @PatchMapping("/consultations/{bookingId}/cancel")
    @PreAuthorize("hasAnyRole('USER','LAWYER','ADMIN')")
    public BookingDto cancel(@PathVariable UUID bookingId, Authentication auth) {
        return platformServices.cancelBooking(bookingId, platformServices.currentUser(auth));
    }

    @PostMapping("/reviews")
    @PreAuthorize("hasRole('USER')")
    public ReviewDto review(Authentication auth, @RequestBody @Valid ReviewRequest request) {
        return platformServices.review(platformServices.currentUser(auth), request.lawyerId(), request.rating(), request.comment());
    }

    @PostMapping("/forum/questions")
    @PreAuthorize("hasAnyRole('USER','LAWYER')")
    public QuestionDto ask(Authentication auth, @RequestBody @Valid QuestionRequest request) {
        return platformServices.askQuestion(platformServices.currentUser(auth), request.title(), request.body());
    }

    @PostMapping("/forum/questions/{questionId}/answers")
    @Secured("ROLE_LAWYER")
    public AnswerDto answer(Authentication auth, @PathVariable UUID questionId, @RequestBody @Valid AnswerRequest request) {
        return platformServices.answerQuestion(platformServices.currentUser(auth), questionId, request.body());
    }

    @GetMapping("/lawyers/me/stats/pdf")
    @PreAuthorize("hasRole('LAWYER')")
    public ResponseEntity<byte[]> statsPdf(Authentication auth, @RequestParam(required = false) LocalDate from,
                                           @RequestParam(required = false) LocalDate to) {
        UserAccount lawyer = platformServices.currentUser(auth);
        byte[] pdf = platformServices.lawyerStatsPdf(lawyer.getId(), LawyerStatsFilter.builder().from(from).to(to).build());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("lawyer-stats.pdf").build().toString())
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @GetMapping("/admin/lawyers/pending")
    @PreAuthorize("hasRole('ADMIN')")
    public PageResponse<UserBriefDto> pendingLawyers(@RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "10") int size) {
        var pending = userRepository.findByRolesContainsAndStatus(
                RoleType.ROLE_LAWYER, UserStatus.LAWYER_PENDING_MODERATION, PageRequest.of(page, size)
        ).map(u -> new UserBriefDto(u.getId(), u.getEmail(), u.getFullName()));
        return PageResponse.from(pending);
    }

    @PatchMapping("/admin/lawyers/{lawyerId}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, String> approve(@PathVariable UUID lawyerId) {
        var lawyer = userRepository.findById(lawyerId).orElseThrow();
        lawyer.setStatus(UserStatus.ACTIVE);
        userRepository.save(lawyer);
        return Map.of("status", "approved");
    }

    @DeleteMapping("/admin/users/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, String> deleteUser(@PathVariable UUID userId) {
        platformServices.deleteUserByAdmin(userId);
        return Map.of("status", "deleted");
    }

    public record UserRegisterRequest(@Email String email, @NotBlank String password, @NotBlank String fullName) {}
    public record LoginRequest(@Email String email, @NotBlank String password) {}
    public record VerifyEmailRequest(@Email String email, @NotBlank String code) {}
    public record ResendVerificationCodeRequest(@Email String email) {}
    public record RefreshRequest(String refreshToken) {}
    public record TimePeriod(DayOfWeek dayOfWeek, LocalTime fromTime, LocalTime toTime) {}
    public record AvailabilityRequest(LocalDate fromDate, LocalDate toDate, List<TimePeriod> periods) {}
    public record BookRequest(UUID slotId, @NotBlank String questionSummary) {}
    public record ReviewRequest(UUID lawyerId, @Min(1) @Max(5) int rating, @NotBlank String comment) {}
    public record QuestionRequest(@NotBlank String title, @NotBlank String body) {}
    public record AnswerRequest(@NotBlank String body) {}
}
