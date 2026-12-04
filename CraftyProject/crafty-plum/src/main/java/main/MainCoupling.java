package main;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Competitiveness;
import de.cesr.crafty.core.dataLoader.ProjectLoader;
import de.cesr.crafty.core.main.MainHeadless;
import de.cesr.crafty.core.modelRunner.ModelRunner;
import de.cesr.crafty.core.output.Listener;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.file.PathTools;
import newCoupler.Mapper;
import newCoupler.CouplingConfig;

public class MainCoupling {


	public static void main(String[] args) {
		System.out.println("--  Starting CRAFTY-PLUM execution  --"); 

		MainHeadless.initializeConfig(args);
		CouplingConfig couplingConfig = CouplingConfig.load(
				ConfigLoader.configPath, ConfigLoader.config.coupling_config_path);
		couplingConfig.apply(ConfigLoader.config);
		System.out.println("Coupling configuration: " + couplingConfig.file());
		ConfigLoader.config.coupled_with_plum = true;
		PathTools.makeDirectory(ConfigLoader.config.plum_output_path + File.separator + "crafty");
		ProjectLoader.pathInitialisation(Paths.get(ConfigLoader.config.project_path));
		MainHeadless.runner = new ModelRunner();
		MainHeadless.runner.start();
		initialzeRun(couplingConfig);

		Mapper mapper = new Mapper(couplingConfig);
		try {
			mapper.setup();
			for (int i = 0; i < Timestep.getSize(); i++) {
				mapper.step();
			}
			mapper.exportDemandSupplyPlots();
			ModelRunner.exportChartsPlots();
		} finally {
			Competitiveness.setCoupledUtilityProvider(null);
		}
	}

	private static void initialzeRun(CouplingConfig couplingConfig) {
		// ProjectLoader.pathInitialisation has already created and selected this run directory.
		String outputFolder = ConfigLoader.config.output_folder_name;
		if (outputFolder == null || outputFolder.isBlank()) {
			throw new IllegalStateException("CRAFTY output folder was not initialized");
		}
		Path outputDirectory = Paths.get(outputFolder);
		if (!Files.isDirectory(outputDirectory)) {
			throw new IllegalStateException("CRAFTY output folder does not exist: " + outputDirectory);
		}
		PathTools.writeFile(outputDirectory.resolve("config.txt").toString(),
				Listener.exportConfigurationFile(), false);
		try {
			Files.copy(couplingConfig.file(), outputDirectory.resolve("coupling-config.yaml"),
					StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			throw new IllegalStateException("Cannot save coupling configuration in " + outputDirectory, e);
		}
	}

}
