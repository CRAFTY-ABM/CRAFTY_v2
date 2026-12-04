package de.cesr.crafty.core.modelRunner;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;

class AbstractModelRunnerStopTest {
	@Test
	void interruptionPreventsRemainingModelStatesFromRunning() throws InterruptedException {
		Config previous = ConfigLoader.config;
		try {
			ConfigLoader.config = new Config();
			AbstractModelRunner runner = new AbstractModelRunner() { };
			AtomicInteger executed = new AtomicInteger();
			runner.scheduleRepeating(state(() -> Thread.currentThread().interrupt()));
			runner.scheduleRepeating(state(executed::incrementAndGet));
			Thread simulation = new Thread(runner::step);
			simulation.start();
			simulation.join();
			assertEquals(0, executed.get());
		} finally {
			ConfigLoader.config = previous;
		}
	}

	private static ModelState state(Runnable action) {
		return new ModelState() {
			@Override public void setup(AbstractModelRunner runner) { }
			@Override public void toSchedule() { }
			@Override public void step() { action.run(); }
		};
	}
}
