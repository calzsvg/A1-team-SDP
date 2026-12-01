import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Random;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import pvp.PvpMatch;
import pvp.PvpClient;
import pvp.PvpProtocol;
import pvp.PvpServer;

/** JUnit 4 checks of the PvP rules: mode selection, augments, the best-of-five series and the state protocol. */
public class PvpJUnitTest {
    /** Starts a match in the given mode and runs the countdown. */
    private static PvpMatch started(boolean augment) {
        PvpMatch match = new PvpMatch(new Random(17));
        int mode = augment ? PvpMatch.AUGMENT : 0;
        match.tick(mode, 0);
        match.tick(PvpMatch.READY | mode, PvpMatch.READY);
        for (int i = 0; i < PvpMatch.COUNTDOWN_TICKS; i++) match.tick(0, 0);
        return match;
    }

    /** Ends the current round in favour of the winner (-1 for a draw). */
    private static void endRound(PvpMatch match, int winner) {
        if (winner != 0) match.hp[0] = 0;
        if (winner != 1) match.hp[1] = 0;
        match.tick(0, 0);
    }

    private static void nextRound(PvpMatch match) {
        for (int i = 0; i < PvpMatch.ROUND_OVER_TICKS; i++) match.tick(0, 0);
    }

    // Mode selection
    @Test
    public void roomsStartInNormalModeAndGuestCannotChangeIt() {
        PvpMatch lobby = new PvpMatch();
        assertEquals(PvpMatch.NORMAL, lobby.mode);
        lobby.tick(0, PvpMatch.AUGMENT);
        assertEquals(PvpMatch.NORMAL, lobby.mode);
    }

    @Test
    public void hostChoosesModeAndItLocksWhenReady() {
        PvpMatch lobby = new PvpMatch();
        lobby.tick(PvpMatch.AUGMENT, 0);
        assertEquals(PvpMatch.AUGMENT_MODE, lobby.mode);
        lobby.tick(PvpMatch.READY, 0);
        assertEquals("Mode is locked once the host is ready", PvpMatch.AUGMENT_MODE, lobby.mode);
        lobby.tick(PvpMatch.READY | PvpMatch.AUGMENT, PvpMatch.READY);
        assertEquals(PvpMatch.COUNTDOWN, lobby.phase);
        assertEquals(PvpMatch.AUGMENT_MODE, lobby.mode);
    }

    // Augments
    @Test
    public void normalModeNeverSpawnsAugments() {
        PvpMatch normal = started(false);
        for (int i = 0; i < 1200; i++) normal.tick(0, 0);
        assertTrue(normal.augments.isEmpty());
        assertEquals(0, normal.effects[0]);
    }

    @Test
    public void firstAugmentAppearsAfterTheDelayNearTheCentre() {
        PvpMatch match = started(true);
        for (int i = 0; i < PvpMatch.FIRST_AUGMENT_TICKS - 1; i++) match.tick(0, 0);
        assertTrue("No augment before the first spawn delay", match.augments.isEmpty());
        match.tick(0, 0);
        assertEquals(1, match.augments.size());
        int y = match.augments.get(0).y;
        assertTrue("Augment spawns near the centre", y > 150 && y < 250);
    }

    @Test
    public void tripleShotFiresThreeBullets() {
        PvpMatch match = started(true);
        match.x[1] = 0;
        match.apply(0, PvpMatch.TRIPLE_SHOT);
        match.tick(PvpMatch.FIRE, 0);
        assertEquals(3, match.shots.size());
    }

    @Test
    public void extraLifeAddsALifeAndIsCapped() {
        PvpMatch match = started(true);
        match.apply(1, PvpMatch.EXTRA_LIFE);
        assertEquals(PvpMatch.START_HP + 1, match.hp[1]);
        for (int i = 0; i < 10; i++) match.apply(1, PvpMatch.EXTRA_LIFE);
        assertEquals(PvpMatch.MAX_HP, match.hp[1]);
    }

    @Test
    public void teleportNeedsTheAugmentMirrorsTheShipAndHasACooldown() {
        PvpMatch match = started(true);
        match.x[1] = 0;
        match.x[0] = 10;
        match.tick(PvpMatch.SKILL, 0);
        assertEquals("Teleport needs the augment", 10, match.x[0]);
        match.apply(0, PvpMatch.TELEPORT);
        match.tick(0, 0);
        match.tick(PvpMatch.SKILL, 0);
        int mirrored = PvpMatch.WIDTH - PvpMatch.SHIP_W - 10;
        assertEquals("Teleport mirrors the ship", mirrored, match.x[0]);
        match.tick(PvpMatch.SKILL, 0);
        assertEquals("Holding the key teleports once", mirrored, match.x[0]);
        match.tick(0, 0);
        match.tick(PvpMatch.SKILL, 0);
        assertEquals("Teleport has a cooldown", mirrored, match.x[0]);
    }

    @Test
    public void augmentsAndLivesResetBetweenRounds() {
        PvpMatch match = started(true);
        match.apply(0, PvpMatch.TRIPLE_SHOT);
        match.apply(1, PvpMatch.EXTRA_LIFE);
        endRound(match, 0);
        assertEquals(PvpMatch.ROUND_OVER, match.phase);
        assertEquals(1, match.wins[0]);
        nextRound(match);
        assertEquals(PvpMatch.PLAYING, match.phase);
        assertEquals(2, match.round);
        assertEquals(0, match.effects[0]);
        assertEquals(PvpMatch.START_HP, match.hp[0]);
        assertEquals(PvpMatch.START_HP, match.hp[1]);
        assertEquals("Mode stays for the whole series", PvpMatch.AUGMENT_MODE, match.mode);
    }

    // Best of five
    @Test
    public void threeRoundWinsDecideTheSeriesEarly() {
        PvpMatch series = started(false);
        endRound(series, 1); nextRound(series);
        endRound(series, 0); nextRound(series);
        endRound(series, 0); nextRound(series);
        assertEquals(PvpMatch.PLAYING, series.phase);
        assertEquals(4, series.round);
        endRound(series, 0);
        assertEquals(PvpMatch.FINISHED, series.phase);
        assertEquals(0, series.winner);
        assertEquals(3, series.wins[0]);
        assertEquals(1, series.wins[1]);
    }

    @Test
    public void tiedSeriesAfterFiveRoundsIsADraw() {
        PvpMatch drawn = started(false);
        endRound(drawn, 0); nextRound(drawn);
        endRound(drawn, 1); nextRound(drawn);
        endRound(drawn, 0); nextRound(drawn);
        endRound(drawn, 1); nextRound(drawn);
        endRound(drawn, -1);
        assertEquals(PvpMatch.FINISHED, drawn.phase);
        assertEquals(-1, drawn.winner);
        assertEquals(5, drawn.round);
    }

    @Test
    public void afterFiveRoundsMoreWinsTakesTheSeries() {
        PvpMatch decided = started(false);
        for (int i = 0; i < 4; i++) { endRound(decided, -1); nextRound(decided); }
        endRound(decided, 1);
        assertEquals(PvpMatch.FINISHED, decided.phase);
        assertEquals(1, decided.winner);
    }

    // Protocol
    @Test
    public void stateRoundTripsThroughTheProtocol() throws IOException {
        PvpMatch snapshot = started(true);
        snapshot.wins[1] = 2;
        snapshot.effects[0] = PvpMatch.EFFECT_TRIPLE | PvpMatch.EFFECT_TELEPORT;
        snapshot.augments.add(new PvpMatch.Augment(PvpMatch.TELEPORT, 50, 60, 2, 0));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PvpProtocol.write(new DataOutputStream(bytes), PvpProtocol.capture(snapshot, 2));
        PvpProtocol.State decoded = PvpProtocol.read(new DataInputStream(
                new ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(PvpMatch.AUGMENT_MODE, decoded.mode);
        assertEquals(2, decoded.wins[1]);
        assertEquals(5, decoded.effects[0]);
        assertEquals(1, decoded.augments.length);
        assertEquals(PvpMatch.TELEPORT, decoded.augments[0][0]);
        assertEquals(50, decoded.augments[0][1]);
    }

    @Test(expected = IOException.class)
    public void invalidModeIsRejected() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PvpProtocol.write(new DataOutputStream(bytes), PvpProtocol.capture(started(true), 2));
        byte[] invalid = bytes.toByteArray();
        invalid[19] = 7;
        PvpProtocol.read(new DataInputStream(new ByteArrayInputStream(invalid)));
    }

    @Test
    public void readyAndAugmentInTheSameTickKeepsTheChosenMode() {
        PvpMatch lobby = new PvpMatch();
        lobby.tick(PvpMatch.READY | PvpMatch.AUGMENT, 0);
        assertEquals("The tick that sets READY still carries the host's choice",
                PvpMatch.AUGMENT_MODE, lobby.mode);
    }

    // Real TCP connection
    private static void await(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(10);
        assertTrue(message, condition.getAsBoolean());
    }

    /** Only the host (the first client seated) chooses the mode; the guest sees it. */
    private static void hostChoosesModeOnce(String room) throws Exception {
        final PvpServer server = new PvpServer("127.0.0.1", 0);
        Thread thread = new Thread(() -> {
            try { server.serve(); } catch (IOException ignored) { }
        });
        thread.start();
        // PvpClient connects on its own thread, so wait for the host to be seated before creating the guest.
        try (PvpClient host = new PvpClient("127.0.0.1", server.getPort(), room)) {
            await(() -> host.getState() != null, "Host connects");
            assertEquals("The first client is the host", 0, host.getPlayer());
            try (PvpClient guest = new PvpClient("127.0.0.1", server.getPort(), room)) {
                await(() -> guest.getState() != null && host.getState().players == 2, "Guest joins the room");
                assertEquals("The second client is the guest", 1, guest.getPlayer());
                guest.setInput(PvpMatch.AUGMENT);
                Thread.sleep(200);
                assertEquals("Guest input does not change the mode", PvpMatch.NORMAL, guest.getState().mode);
                host.setInput(PvpMatch.AUGMENT);
                await(() -> guest.getState().mode == PvpMatch.AUGMENT_MODE, "Guest sees the host's mode");
            }
        } finally {
            server.close(); thread.join(3000);
        }
    }

    @Test(timeout = 120000)
    public void modeSelectionIsStableOverRepeatedConnections() throws Exception {
        for (int i = 0; i < 20; i++) hostChoosesModeOnce(String.format("%03d", i));
    }
}
