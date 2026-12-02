package net.linlan.dsh.domain.agent.service.run;

import net.linlan.dsh.domain.agent.model.valobj.InboxTarget;
import net.linlan.dsh.domain.agent.service.Inbox;
import net.linlan.dsh.domain.agent.service.LoggingInboxNotifications;
import net.linlan.dsh.domain.model.entity.Message;
import net.linlan.dsh.domain.model.entity.MessageSource;
import net.linlan.dsh.domain.model.valobj.TextBlock;
import net.linlan.dsh.domain.session.event.model.entity.SessionEvent;
import net.linlan.dsh.domain.session.event.model.entity.SessionHeader;
import net.linlan.dsh.domain.session.event.model.entity.SessionLog;
import net.linlan.dsh.domain.session.event.model.valobj.TurnEndReason;
import net.linlan.dsh.domain.session.event.service.SessionEventFactory;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AgentRunFactoryRecoveryTest {

    @Test
    void resumeClosesOnlyOneDanglingTurnAndRestoresClaim() {
        SessionLog session = session("resume", 0);
        Inbox inbox = new Inbox(session, LoggingInboxNotifications.INSTANCE);
        inbox.append(InboxTarget.NEXT_TURN, message("live"));
        inbox.claim(InboxTarget.NEXT_TURN, 1);
        session.append(SessionEventFactory.turnStart());

        AgentRunFactory.closeInterruptedTurn(session);
        AgentRunFactory.closeInterruptedTurn(session);

        assertEquals(1, session.events().stream().filter(SessionEvent.TurnEnd.class::isInstance).count());
        SessionEvent.TurnEnd end = (SessionEvent.TurnEnd) session.lastEvent();
        assertInstanceOf(TurnEndReason.Interrupted.class, end.reason());

        Inbox restored = new Inbox(session, LoggingInboxNotifications.INSTANCE);
        restored.restoreInterrupted();
        assertEquals(List.of("live"), restored.nextTurn().stream().map(Message::id).toList());
    }

    @Test
    void forkDoesNotCloseOrReviveParentClaimButRecoversLiveChildClaim() {
        SessionLog parent = session("parent", 0);
        Inbox parentInbox = new Inbox(parent, LoggingInboxNotifications.INSTANCE);
        parentInbox.append(InboxTarget.NEXT_TURN, message("parent-claim"));
        parentInbox.claim(InboxTarget.NEXT_TURN, 1);
        parent.append(SessionEventFactory.turnStart());
        List<SessionEvent> prefix = parent.events();

        SessionLog fork = new SessionLog("fork", SessionHeader.forFork(
                "fork", Instant.now(), "/tmp", "parent", prefix.size(), null));
        fork.restore(prefix);

        AgentRunFactory.closeInterruptedTurn(fork);
        assertEquals(prefix.size(), fork.size(), "父前缀中的悬空 turn 不属于子 live suffix");

        Inbox child = new Inbox(fork, LoggingInboxNotifications.INSTANCE);
        child.append(InboxTarget.NEXT_TURN, message("child-claim"));
        child.claim(InboxTarget.NEXT_TURN, 1);
        fork.append(SessionEventFactory.turnStart());
        AgentRunFactory.closeInterruptedTurn(fork);

        Inbox recovered = new Inbox(fork, LoggingInboxNotifications.INSTANCE);
        recovered.restoreInterrupted();
        assertEquals(List.of("child-claim"), recovered.nextTurn().stream().map(Message::id).toList());
        assertEquals(1, fork.events().stream().filter(SessionEvent.TurnEnd.class::isInstance).count());
    }

    private static SessionLog session(String id, int seedLength) {
        return new SessionLog(id, SessionHeader.forFork(
                id, Instant.now(), "/tmp", null, seedLength, null));
    }

    private static Message message(String id) {
        return new Message(id, "user", List.of(new TextBlock(id)), new MessageSource.UserSource());
    }
}
