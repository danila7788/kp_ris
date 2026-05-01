package org.example.lawyer_platform.service;

import org.example.lawyer_platform.domain.*;
import org.example.lawyer_platform.repository.ConsultationBookingRepository;
import org.example.lawyer_platform.repository.ForumAnswerRepository;
import org.example.lawyer_platform.repository.ForumQuestionRepository;
import org.example.lawyer_platform.repository.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/ui")
public class UiFragmentsController {
    private final PlatformServices platformServices;
    private final AuthService authService;
    private final UserRepository userRepository;
    private final ConsultationBookingRepository bookingRepository;
    private final ForumQuestionRepository questionRepository;
    private final ForumAnswerRepository answerRepository;

    public UiFragmentsController(PlatformServices platformServices, AuthService authService, UserRepository userRepository, ConsultationBookingRepository bookingRepository, ForumQuestionRepository questionRepository, ForumAnswerRepository answerRepository) {
        this.platformServices = platformServices;
        this.authService = authService;
        this.userRepository = userRepository;
        this.bookingRepository = bookingRepository;
        this.questionRepository = questionRepository;
        this.answerRepository = answerRepository;
    }

    @GetMapping("/fragments/lawyers")
    public String lawyers(@RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "10") int size,
                          Model model) {
        model.addAttribute("data", platformServices.searchLawyers(PageRequest.of(page, size)).getContent());
        return "ui/fragments :: lawyersList";
    }

    @GetMapping("/fragments/slots")
    public String slots(@RequestParam UUID lawyerId,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "10") int size,
                        Model model) {
        model.addAttribute("slots", platformServices.availableSlots(lawyerId, PageRequest.of(page, size)).getContent());
        return "ui/fragments :: slotsList";
    }

    @GetMapping("/fragments/forum")
    public String forum(@RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "10") int size,
                        Model model) {
        var questions = questionRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(page, size)).getContent();
        model.addAttribute("questions", questions);
        return "ui/fragments :: forumList";
    }

    @GetMapping("/fragments/question-answers")
    public String questionAnswers(@RequestParam UUID questionId, Model model) {
        model.addAttribute("answers", answerRepository.findByQuestionId(questionId));
        return "ui/fragments :: answersList";
    }

    @GetMapping("/fragments/my-bookings")
    public String myBookings(Authentication auth, Model model) {
        UserAccount user = platformServices.currentUser(auth);
        List<ConsultationBooking> bookings = user.getRoles().contains(RoleType.ROLE_LAWYER)
                ? bookingRepository.findByLawyerId(user.getId())
                : bookingRepository.findByClientId(user.getId());
        model.addAttribute("bookings", bookings);
        model.addAttribute("isLawyer", user.getRoles().contains(RoleType.ROLE_LAWYER));
        return "ui/fragments :: bookingsList";
    }

    @GetMapping("/fragments/pending-lawyers")
    public String pendingLawyers(Model model) {
        model.addAttribute("pending", userRepository.findByRolesContainsAndStatus(
                RoleType.ROLE_LAWYER, UserStatus.LAWYER_PENDING_MODERATION, PageRequest.of(0, 50)
        ).getContent());
        return "ui/fragments :: pendingLawyersList";
    }

    @PostMapping("/actions/register-user")
    public String registerUser(@RequestParam String email, @RequestParam String password, @RequestParam String fullName, Model model) {
        authService.registerUser(email, password, fullName);
        model.addAttribute("message", "Регистрация завершена. Код подтверждения отправлен на email.");
        return "ui/fragments :: actionResult";
    }

    @PostMapping("/actions/verify-email")
    public String verifyEmail(@RequestParam String email, @RequestParam String code, Model model) {
        authService.verifyEmail(email, code);
        model.addAttribute("message", "Email успешно подтвержден.");
        return "ui/fragments :: actionResult";
    }

    @PostMapping("/actions/resend-code")
    public String resendCode(@RequestParam String email, Model model) {
        authService.resendVerificationCode(email);
        model.addAttribute("message", "Код подтверждения отправлен повторно.");
        return "ui/fragments :: actionResult";
    }

    @PostMapping("/actions/book")
    public String book(@RequestParam UUID slotId, @RequestParam String questionSummary, Authentication auth, Model model) {
        model.addAttribute("message", "Бронь создана: " + platformServices.book(slotId, platformServices.currentUser(auth), questionSummary).zoomJoinUrl());
        return "ui/fragments :: actionResult";
    }

    @PostMapping("/actions/cancel-booking")
    public String cancelBooking(@RequestParam UUID bookingId, Authentication auth, Model model) {
        platformServices.cancelBooking(bookingId, platformServices.currentUser(auth));
        model.addAttribute("message", "Консультация отменена.");
        return "ui/fragments :: actionResult";
    }

    @PostMapping("/actions/ask-question")
    public String askQuestion(@RequestParam String title, @RequestParam String body, Authentication auth, Model model) {
        platformServices.askQuestion(platformServices.currentUser(auth), title, body);
        model.addAttribute("message", "Вопрос опубликован.");
        return "ui/fragments :: actionResult";
    }

    @PostMapping("/actions/answer-question")
    public String answerQuestion(@RequestParam UUID questionId, @RequestParam String body, Authentication auth, Model model) {
        platformServices.answerQuestion(platformServices.currentUser(auth), questionId, body);
        model.addAttribute("message", "Ответ опубликован.");
        return "ui/fragments :: actionResult";
    }

    @PostMapping("/actions/review")
    public String review(@RequestParam UUID lawyerId, @RequestParam int rating, @RequestParam String comment, Authentication auth, Model model) {
        platformServices.review(platformServices.currentUser(auth), lawyerId, rating, comment);
        model.addAttribute("message", "Отзыв добавлен.");
        return "ui/fragments :: actionResult";
    }

    @PostMapping("/actions/approve-lawyer")
    public String approveLawyer(@RequestParam UUID lawyerId, Model model) {
        UserAccount lawyer = userRepository.findById(lawyerId).orElseThrow();
        lawyer.setStatus(UserStatus.ACTIVE);
        userRepository.save(lawyer);
        model.addAttribute("message", "Юрист одобрен.");
        return "ui/fragments :: actionResult";
    }

    @PostMapping("/actions/delete-user")
    public String deleteUser(@RequestParam UUID userId, Model model) {
        platformServices.deleteUserByAdmin(userId);
        model.addAttribute("message", "Пользователь удален.");
        return "ui/fragments :: actionResult";
    }
}
