package de.cesr.crafty.institution.communication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommunicationNetworkPngWriterTest {
    @Test void readsQuotedCsvAndRendersOneGraphPerYear(@TempDir Path dir) throws Exception {
        var request = new CommunicationMessage("2027-1-a-1", "a", "b", MessageType.REQUEST,
                "Please, review \"p\"\nand reply", 2027, 1, null, null, "PROCESSED");
        var accept = new CommunicationMessage("2027-2-b-1", "b", "a", MessageType.ACCEPT,
                "Agreed", 2027, 2, null, request.id(), "DELIVERED_FALLBACK");
        var unprocessed = new CommunicationMessage("2031-3-a-1", "a", "b", MessageType.PROPOSE,
                "Another change", 2031, 3, null, null, "UNPROCESSED_MAX_ROUNDS");
        CommunicationMessageCsvWriter.write(dir, result(2027, request, accept));
        CommunicationMessageCsvWriter.write(dir, result(2031, unprocessed));

        Map<Integer, List<CommunicationNetworkData.Event>> years = CommunicationNetworkData.read(dir.resolve("messages.csv"));
        assertEquals(2, years.get(2027).size());
        assertEquals(1, years.get(2031).size());
        assertEquals(request.id(), years.get(2027).get(0).id());
        assertEquals("DELIVERED_FALLBACK", years.get(2027).get(1).status());
        assertEquals(1, CommunicationNetworkData.explicitlyAcceptedRequests(years.get(2027)).size());
        assertTrue(CommunicationNetworkData.explicitlyAcceptedRequests(years.get(2027)).contains(request.id()));
        assertTrue(CommunicationNetworkData.explicitlyAcceptedRequests(years.get(2031)).isEmpty());

        List<Path> pngs = CommunicationNetworkPngWriter.writeAll(dir.resolve("messages.csv"), dir.resolve("graphs"));
        assertEquals(2, pngs.size());
        for (Path png : pngs) {
            assertTrue(Files.size(png) > 10_000);
            BufferedImage image = ImageIO.read(png.toFile());
            assertNotNull(image);
            assertTrue(image.getWidth() >= 1000);
            assertFalse(allWhite(image));
        }
    }

    @Test void onlyReverseLinkedAcceptCounts(@TempDir Path dir) throws Exception {
        var request = new CommunicationNetworkData.Event(2027, 1, "request", "a", "b",
                MessageType.REQUEST, "", "PROCESSED");
        var wrongDirection = new CommunicationNetworkData.Event(2027, 2, "wrong", "a", "b",
                MessageType.ACCEPT, "request", "PROCESSED");
        var unlinked = new CommunicationNetworkData.Event(2027, 2, "unlinked", "b", "a",
                MessageType.ACCEPT, "", "PROCESSED");
        assertTrue(CommunicationNetworkData.explicitlyAcceptedRequests(
                List.of(request, wrongDirection, unlinked)).isEmpty());
    }

    @Test void policyVectorsUseSortedCsvDeltasAndIncludeSilentInstitutions(@TempDir Path dir) throws Exception {
        String header = "decision_year,institution_id,policy_id,round_0_decision,final_applied_decision,delta,changed\n";
        Files.writeString(dir.resolve("silent_policy_initial_final.csv"), header
                + "2027,silent,z,2.0,1.0,-1.0,true\n"
                + "2027,silent,a,0.0,0.0,0.0,false\n"
                + "2031,silent,a,1.0,2.0,1.0,true\n");
        assertEquals(Set.of("silent"), CommunicationPolicyVectorData.institutions(dir));
        var values = CommunicationPolicyVectorData.read(dir, 2027, Set.of("silent")).get("silent");
        assertEquals(List.of("a", "z"), values.stream().map(CommunicationPolicyVectorData.Value::policyId).toList());
        assertEquals(2.0, values.get(1).initial());
        assertEquals(1.0, values.get(1).finalDecision());
        assertEquals(-1.0, values.get(1).delta());
    }

    private static NegotiationManager.Result result(int year, CommunicationMessage... messages) {
        return new NegotiationManager.Result(year, List.of("a", "b"), 3, "MAX_ROUNDS",
                false, Map.of(), List.of(), List.of(messages));
    }

    private static boolean allWhite(BufferedImage image) {
        for (int y = 0; y < image.getHeight(); y += 10) {
            for (int x = 0; x < image.getWidth(); x += 10) {
                if ((image.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF) return false;
            }
        }
        return true;
    }
}
