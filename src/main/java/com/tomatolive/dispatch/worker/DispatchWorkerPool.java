package com.tomatolive.dispatch.worker;

import com.tomatolive.dispatch.application.DispatchProperties;
import com.tomatolive.dispatch.application.DispatchService;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** N virtual-thread workers pulling jobs from the Postgres queue. Never runs inside an HTTP request. */
@Component
@ConditionalOnProperty(name = "app.dispatch.enabled", havingValue = "true", matchIfMissing = true)
public class DispatchWorkerPool implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(DispatchWorkerPool.class);

    private final DispatchService dispatchService;
    private final DispatchProperties props;
    private final List<Thread> workers = new ArrayList<>();
    private volatile boolean running;

    public DispatchWorkerPool(DispatchService dispatchService, DispatchProperties props) {
        this.dispatchService = dispatchService;
        this.props = props;
    }

    @Override
    public synchronized void start() {
        running = true;
        for (int i = 0; i < props.workers(); i++) {
            workers.add(Thread.ofVirtual().name("dispatch-worker-" + i).start(this::loop));
        }
        log.info("Started {} dispatch workers", props.workers());
    }

    private void loop() {
        while (running) {
            try {
                if (!dispatchService.processNextJob()) {
                    Thread.sleep(props.idlePoll().toMillis());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                log.error("Dispatch iteration failed", e);
                sleepQuietly();
            }
        }
    }

    private void sleepQuietly() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public synchronized void stop() {
        running = false;
        workers.forEach(Thread::interrupt);
        workers.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
