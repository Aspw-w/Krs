package com.instrumentalist.krs.utils.network;

import com.instrumentalist.krs.hacks.features.world.NoLoadingDelay;
import com.instrumentalist.krs.utils.IMinecraft;
import net.minecraft.client.resources.server.PackLoadFeedback;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

public final class EarlyPackFeedback implements PackLoadFeedback, IMinecraft {
    private static final int MIN_DELAY_MS = 350;
    private static final int MAX_DELAY_MS = 650;

    private enum State {
        SCHEDULED,
        SENT
    }

    private final PackLoadFeedback delegate;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();

    public EarlyPackFeedback(PackLoadFeedback delegate) {
        this.delegate = delegate;
    }

    @Override
    public void reportUpdate(UUID id, PackLoadFeedback.Update result) {
        delegate.reportUpdate(id, result);
        if (result != PackLoadFeedback.Update.DOWNLOADED || !NoLoadingDelay.isActive())
            return;

        states.put(id, State.SCHEDULED);
        int delay = ThreadLocalRandom.current().nextInt(MIN_DELAY_MS, MAX_DELAY_MS + 1);
        CompletableFuture.delayedExecutor(delay, TimeUnit.MILLISECONDS).execute(() -> mc.execute(() -> sendEarly(id)));
    }

    @Override
    public void reportFinalResult(UUID id, PackLoadFeedback.FinalResult result) {
        State state = states.get(id);
        if (state == State.SENT && (result == PackLoadFeedback.FinalResult.APPLIED || result == PackLoadFeedback.FinalResult.ACTIVATION_FAILED))
            return;

        if (state == State.SCHEDULED && result == PackLoadFeedback.FinalResult.APPLIED) {
            states.put(id, State.SENT);
            delegate.reportFinalResult(id, result);
            return;
        }

        states.remove(id);
        delegate.reportFinalResult(id, result);
    }

    private void sendEarly(UUID id) {
        if (!states.replace(id, State.SCHEDULED, State.SENT))
            return;
        delegate.reportFinalResult(id, PackLoadFeedback.FinalResult.APPLIED);
    }
}
