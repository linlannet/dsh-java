package net.linlan.dsh.domain.agent.service;

import net.linlan.dsh.domain.agent.model.valobj.InboxTarget;
import net.linlan.dsh.domain.model.entity.Message;
import net.linlan.dsh.domain.model.entity.MessageSource;
import net.linlan.dsh.domain.model.valobj.TextBlock;
import net.linlan.dsh.domain.session.event.model.entity.SessionHeader;
import net.linlan.dsh.domain.session.event.model.entity.SessionLog;
import net.linlan.dsh.domain.session.event.model.valobj.TurnEndReason;
import net.linlan.dsh.domain.session.event.service.SessionEventFactory;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InboxRecoveryTest {

    @Test
    void returnsUnopenedClaimInOrderOnlyOnce() {
        SessionLog session = session("ordered");
        Inbox inbox = new Inbox(session, LoggingInboxNotifications.INSTANCE);
        Message first = message("first");
        Message second = message("second");
        Message turn = message("turn");
        inbox.append(InboxTarget.NEXT_STEP, first);
        inbox.append(InboxTarget.NEXT_STEP, second);
        inbox.append(InboxTarget.NEXT_TURN, turn);

        List<Message> claimed = inbox.claim(InboxTarget.NEXT_TURN, 1);
        assertEquals(List.of("first", "second", "turn"), claimed.stream().map(Message::id).toList());

        inbox.returnClaims();
        int eventsAfterReturn = session.size();
        inbox.returnClaims();

        assertEquals(List.of("first", "second", "turn"), inbox.nextTurn().stream().map(Message::id).toList());
        assertEquals(eventsAfterReturn, session.size());
    }

    @Test
    void clearPreventsClaimFromBeingReturned() {
        SessionLog session = session("cleared");
        Inbox inbox = new Inbox(session, LoggingInboxNotifications.INSTANCE);
        inbox.append(InboxTarget.NEXT_TURN, message("discard"));
        inbox.claim(InboxTarget.NEXT_TURN, 1);

        inbox.clear();
        inbox.returnClaims();

        assertTrue(inbox.nextTurn().isEmpty());
        assertFalse(inbox.hasPending());
    }

    @Test
    void interruptedClaimIsRestoredFromReplayWithoutDuplicates() {
        SessionLog session = session("interrupted");
        Inbox original = new Inbox(session, LoggingInboxNotifications.INSTANCE);
        original.append(InboxTarget.NEXT_TURN, message("recover"));
        original.claim(InboxTarget.NEXT_TURN, 1);
        session.append(SessionEventFactory.turnStart());
        session.append(SessionEventFactory.turnEnd(new TurnEndReason.Interrupted()));

        Inbox restored = new Inbox(session, LoggingInboxNotifications.INSTANCE);
        restored.restoreInterrupted();
        restored.restoreInterrupted();

        assertEquals(List.of("recover"), restored.nextTurn().stream().map(Message::id).toList());
    }

    @Test
    void stepStartAndNonInterruptedEndingSettleClaims() {
        SessionLog steppedSession = session("stepped");
        Inbox stepped = new Inbox(steppedSession, LoggingInboxNotifications.INSTANCE);
        stepped.append(InboxTarget.NEXT_TURN, message("opened"));
        stepped.claim(InboxTarget.NEXT_TURN, 1);
        steppedSession.append(SessionEventFactory.stepStart(1, 1));
        steppedSession.append(SessionEventFactory.turnEnd(new TurnEndReason.Interrupted()));

        Inbox steppedReplay = new Inbox(steppedSession, LoggingInboxNotifications.INSTANCE);
        steppedReplay.restoreInterrupted();
        assertTrue(steppedReplay.nextTurn().isEmpty());

        SessionLog completedSession = session("completed");
        Inbox completed = new Inbox(completedSession, LoggingInboxNotifications.INSTANCE);
        completed.append(InboxTarget.NEXT_TURN, message("completed-claim"));
        completed.claim(InboxTarget.NEXT_TURN, 1);
        completedSession.append(SessionEventFactory.turnEnd(new TurnEndReason.Completed()));

        Inbox completedReplay = new Inbox(completedSession, LoggingInboxNotifications.INSTANCE);
        completedReplay.restoreInterrupted();
        assertTrue(completedReplay.nextTurn().isEmpty());
    }

    private static SessionLog session(String id) {
        return new SessionLog(id, SessionHeader.create(id, Instant.now(), "/tmp", null));
    }

    private static Message message(String id) {
        return new Message(id, "user", List.of(new TextBlock(id)), new MessageSource.UserSource());
    }
}
