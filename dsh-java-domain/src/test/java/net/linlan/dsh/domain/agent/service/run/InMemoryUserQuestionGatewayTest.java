package net.linlan.dsh.domain.agent.service.run;

import net.linlan.dsh.domain.agent.contract.outbound.UserQuestionGateway;
import net.linlan.dsh.domain.agent.contract.outbound.UserQuestionGateway.UserAnswer;
import net.linlan.dsh.domain.agent.contract.outbound.UserQuestionGateway.UserQuestionRequest;
import net.linlan.dsh.domain.agent.service.ask.UserQuestionError;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryUserQuestionGatewayTest {

    private static UserQuestionRequest request(Long timeoutMs) {
        var question = new net.linlan.dsh.domain.agent.contract.outbound.UserQuestionGateway.Question(
                "q1", "Continue?", "Confirm", List.of(), false);
        return new UserQuestionRequest(List.of(question), "agent-1", timeoutMs);
    }

    @Test
    void invalidTimeoutIsRejectedWithBadTimeout() {
        var gateway = new InMemoryUserQuestionGateway();

        UserQuestionError zero = assertThrows(UserQuestionError.class,
                () -> gateway.ask(request(0L)));
        assertEquals(UserQuestionError.BAD_TIMEOUT, zero.errorCode());

        UserQuestionError negative = assertThrows(UserQuestionError.class,
                () -> gateway.ask(request(-5L)));
        assertEquals(UserQuestionError.BAD_TIMEOUT, negative.errorCode());

        UserQuestionError tooLarge = assertThrows(UserQuestionError.class,
                () -> gateway.ask(request(InMemoryUserQuestionGateway.MAX_TIMEOUT_MS + 1)));
        assertEquals(UserQuestionError.BAD_TIMEOUT, tooLarge.errorCode());
    }

    @Test
    void expiredQuestionFailsWithAskTimedOutAndRejectsLateAnswer() throws Exception {
        var gateway = new InMemoryUserQuestionGateway();
        AtomicReference<String> pendingId = new AtomicReference<>();
        // 等待提问注册到待处理列表后再让它自然超时
        CompletableFuture<RuntimeException> failure = CompletableFuture.supplyAsync(() -> {
            try {
                gateway.ask(request(80L));
                return null;
            } catch (RuntimeException e) {
                return e;
            }
        });
        for (int i = 0; i < 50 && gateway.getPendingQuestions().isEmpty(); i++) {
            Thread.sleep(5);
        }
        gateway.getPendingQuestions().forEach(question -> pendingId.set(question.requestId()));
        assertNotNull(pendingId.get());

        RuntimeException error = failure.get();
        assertInstanceOf(UserQuestionError.class, error);
        assertEquals(UserQuestionError.ASK_TIMED_OUT, ((UserQuestionError) error).errorCode());
        assertTrue(gateway.getPendingQuestions().isEmpty());
        assertFalse(gateway.submitAnswer(pendingId.get(), new UserAnswer(List.of())),
                "超时后的问题不再接受回答");
    }

    @Test
    void heldTimeoutWaitsIndefinitelyAndAcceptsLateAnswer() throws Exception {
        var gateway = new InMemoryUserQuestionGateway(50L);
        CompletableFuture<UserAnswer> answerFuture = CompletableFuture.supplyAsync(
                () -> gateway.ask(request(null)));
        for (int i = 0; i < 50 && gateway.getPendingQuestions().isEmpty(); i++) {
            Thread.sleep(5);
        }
        String requestId = gateway.getPendingQuestions().get(0).requestId();

        assertTrue(gateway.holdTimeout(requestId));
        InMemoryUserQuestionGateway.TimeoutView heldView = gateway.watchTimeout(requestId);
        assertNotNull(heldView);
        assertTrue(heldView.held());
        assertNull(heldView.remainingMs());

        // 超过原默认超时后仍保持待回答
        Thread.sleep(120);
        assertFalse(answerFuture.isDone());

        var answer = new UserAnswer(List.of(new UserQuestionGateway.Answer("q1", List.of("Yes"), null)));
        assertTrue(gateway.submitAnswer(requestId, answer));
        assertEquals("Yes", answerFuture.get().answers().get(0).selected().get(0));
    }

    @Test
    void explicitTimeoutUsesPositiveMilliseconds() {
        var gateway = new InMemoryUserQuestionGateway();
        CompletableFuture<UserAnswer> answerFuture = CompletableFuture.supplyAsync(
                () -> gateway.ask(request(5000L)));
        for (int i = 0; i < 50 && gateway.getPendingQuestions().isEmpty(); i++) {
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        var question = gateway.getPendingQuestions().get(0);
        assertEquals(5000L, question.timeoutMs());
        assertTrue(gateway.watchTimeout(question.requestId()).remainingMs() > 0);

        var answer = new UserAnswer(List.of(new UserQuestionGateway.Answer("q1", List.of("Yes"), null)));
        assertTrue(gateway.submitAnswer(question.requestId(), answer));
        assertEquals("Yes", answerFuture.join().answers().get(0).selected().get(0));
    }

    @Test
    void submitUnknownQuestionIsRejected() {
        var gateway = new InMemoryUserQuestionGateway();
        assertFalse(gateway.submitAnswer("missing", new UserAnswer(List.of())));
        assertNull(gateway.watchTimeout("missing"));
        assertFalse(gateway.holdTimeout("missing"));
    }
}
