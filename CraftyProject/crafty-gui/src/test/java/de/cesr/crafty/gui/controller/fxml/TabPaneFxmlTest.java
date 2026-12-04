package de.cesr.crafty.gui.controller.fxml;

import static org.junit.jupiter.api.Assertions.assertEquals;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;

import javafx.scene.control.SplitPane;

class TabPaneFxmlTest {
	@Test
	void workspaceRootIsInjectedIntoController() throws Exception {
		var factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		var resource = getClass().getResource("/fxmlControllers/TabPaneFXML.fxml");
		var document = factory.newDocumentBuilder().parse(resource.toExternalForm());
		String rootId = document.getDocumentElement().getAttributeNS("http://javafx.com/fxml/1", "id");
		assertEquals("workspaceSplit", rootId);
		assertEquals(SplitPane.class, TabPaneController.class.getDeclaredField(rootId).getType());
	}
}
