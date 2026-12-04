package de.cesr.crafty.core.cli;

/** One YAML-configured land-use control and its direct input directory. */
public class MaskConfig {
	public String name;
	public boolean isforced;
	public Integer priority;
	public String directoryPath;

	@Override
	public String toString() {
		return "MaskConfig[name=" + name + ", isforced=" + isforced + ", priority=" + priority
				+ ", directoryPath=" + directoryPath + "]";
	}
}
