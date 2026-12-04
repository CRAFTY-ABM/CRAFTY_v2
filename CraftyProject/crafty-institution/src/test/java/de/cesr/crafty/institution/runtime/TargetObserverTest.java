package de.cesr.crafty.institution.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.crafty.Aft;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.institution.model.CraftyElementRef;
import de.cesr.crafty.institution.model.EffectType;
import de.cesr.crafty.institution.model.NormalizationType;
import de.cesr.crafty.institution.model.SpatialScope;
import de.cesr.crafty.institution.model.TargetDefinition;

class TargetObserverTest {
	private static final SpatialScope ALL = new SpatialScope(SpatialScope.Type.ALL_CELLS, "");

	@Test
	void aggregatesAftSharesAcrossSelectedCells() {
		List<Cell> cells = List.of(cell(1, "AF"), cell(2, "AF"), cell(3, "CW"));
		TargetObserver observer = observer(cells, Map.of(), new AtomicReference<>(0.0));
		TargetDefinition target = target("land", NormalizationType.RAW,
				new CraftyElementRef(EffectType.AFT, "AF", 1),
				new CraftyElementRef(EffectType.AFT, "CW", 1));

		TargetObservation observation = observer.observe(target, ALL);

		assertEquals(2.0 / 3.0, observation.components().get("AF"), 1.0e-12);
		assertEquals(1.0 / 3.0, observation.components().get("CW"), 1.0e-12);
		assertEquals(0.5, observation.normalizedValue(), 1.0e-12);
	}

	@Test
	void calculatesExternalBaselineRatioAndHandlesZeroBaseline() {
		AtomicReference<Double> external = new AtomicReference<>(2.0);
		TargetObserver observer = observer(List.of(), Map.of(), external);
		TargetDefinition target = target("external", NormalizationType.BASELINE_RATIO,
				new CraftyElementRef(EffectType.EXTERNAL, "signal", 1));

		assertEquals(1, observer.observe(target, ALL).normalizedValue());
		external.set(3.0);
		assertEquals(1.5, observer.observe(target, ALL).normalizedValue());

		TargetObserver zeroObserver = observer(List.of(), Map.of(), new AtomicReference<>(0.0));
		assertTrue(Double.isNaN(zeroObserver.observe(target, ALL).normalizedValue()));
	}

	@Test
	void recordsExternalBaselineWhenFirstAnnualValueArrives() {
		AtomicReference<Double> external = new AtomicReference<>(Double.NaN);
		TargetObserver observer = observer(List.of(), Map.of(), external);
		TargetDefinition target = target("external", NormalizationType.BASELINE_RATIO,
				new CraftyElementRef(EffectType.EXTERNAL, "signal", 1));

		assertTrue(Double.isNaN(observer.observe(target, ALL).baselineValue()));
		external.set(2.0);
		TargetObservation firstAvailable = observer.observe(target, ALL);
		assertEquals(2.0, firstAvailable.baselineValue());
		assertEquals(1.0, firstAvailable.normalizedValue());
		external.set(3.0);
		assertEquals(1.5, observer.observe(target, ALL).normalizedValue());
	}

	@Test
	void keepsIndependentBaselinesForDifferentSpatialScopes() {
		AtomicReference<Double> external = new AtomicReference<>(2.0);
		TargetObserver observer = observer(List.of(), Map.of(), external);
		TargetDefinition target = target("external", NormalizationType.BASELINE_RATIO,
				new CraftyElementRef(EffectType.EXTERNAL, "signal", 1));
		SpatialScope paradigm = new SpatialScope(SpatialScope.Type.PARADIGM, "EM");

		assertEquals(1, observer.observe(target, ALL).normalizedValue());
		external.set(4.0);
		assertEquals(1, observer.observe(target, paradigm).normalizedValue());
		assertEquals(2, observer.observe(target, ALL).normalizedValue());
	}

	@Test
	void serviceGapTracksDemandAndSupplyTogether() {
		Cell cell = cell(1, "AF");
		AtomicReference<Double> demand = new AtomicReference<>(12.0);
		AtomicReference<Double> supply = new AtomicReference<>(5.0);
		TargetObserver observer = new TargetObserver(scope -> List.of(cell), (c, service) -> supply.get(),
				(cells, service) -> demand.get(), name -> 0, new ObservationBaselines());
		TargetDefinition target = target("market", NormalizationType.RAW,
				new CraftyElementRef(EffectType.SERVICE_GAP, "food", 2));

		assertEquals(-7, observer.observe(target, ALL).normalizedValue());
		demand.set(18.0);
		supply.set(8.0);
		assertEquals(-10, observer.observe(target, ALL).components().get("food"));
		assertEquals(-10, observer.observe(target, ALL).normalizedValue());
		supply.set(20.0);
		assertEquals(2, observer.observe(target, ALL).normalizedValue());
	}

	@Test
	void serviceGapUsesTheSameWeightedAggregationAsSupply() {
		Cell cell = cell(1, "AF");
		TargetObserver observer = new TargetObserver(scope -> List.of(cell),
				(c, service) -> service.equals("food") ? 4 : 9,
				(cells, service) -> service.equals("food") ? 10 : 7,
				name -> 0, new ObservationBaselines());
		TargetDefinition target = target("market", NormalizationType.RAW,
				new CraftyElementRef(EffectType.SERVICE_GAP, "food", 2),
				new CraftyElementRef(EffectType.SERVICE_GAP, "wood", 1));

		TargetObservation observation = observer.observe(target, ALL);
		assertEquals(-6, observation.components().get("food"));
		assertEquals(2, observation.components().get("wood"));
		assertEquals(-10.0 / 3.0, observation.normalizedValue(), 1.0e-12);
	}

	@Test
	void serviceGapRejectsWeightsThatWouldReverseTheSign() {
		assertThrows(IllegalArgumentException.class, () -> target("market", NormalizationType.RAW,
				new CraftyElementRef(EffectType.SERVICE_GAP, "food", -1)));
	}

	private static TargetObserver observer(List<Cell> cells, Map<Cell, Double> services,
			AtomicReference<Double> external) {
		return new TargetObserver(scope -> cells, (cell, service) -> services.getOrDefault(cell, 0.0),
				(selected, service) -> 0,
				name -> external.get(), new ObservationBaselines());
	}

	private static TargetDefinition target(String id, NormalizationType normalization,
			CraftyElementRef... elements) {
		return new TargetDefinition(id, id, List.of(elements), normalization, Map.of());
	}

	private static Cell cell(int x, String owner) {
		Cell cell = new Cell(x, 0);
		cell.setOwner(new Aft(owner));
		return cell;
	}
}
