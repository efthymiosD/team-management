package com.decoupledx.teammanagement.matchsides

import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.Executor

class ProposalEventExecutor implements Executor {

    private final Deque<Runnable> waiting = new ConcurrentLinkedDeque<>()
    volatile boolean paused

    @Override
    void execute(Runnable task) {
        if (paused) {
            waiting.addLast(task)
        } else {
            task.run()
        }
    }

    void deliverLatest() {
        waiting.removeLast().run()
    }

    void resume() {
        paused = false
        Runnable task
        while ((task = waiting.pollFirst()) != null) {
            task.run()
        }
    }
}
