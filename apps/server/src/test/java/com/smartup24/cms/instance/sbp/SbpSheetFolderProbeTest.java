package com.smartup24.cms.instance.sbp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.smartup24.cms.instance.common.xlsx.XlsxLimits;
import com.smartup24.cms.instance.sbp.loads.SbpHeaderGuess;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader;
import com.smartup24.cms.instance.sbp.loads.SbpLoadSheetReader.Scan;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Header;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * A probe, not a check of the build: reads every sheet of every xlsx file of the folders a person names and writes
 * where the header is found and what the columns are called, so the result can be compared with another reading of
 * the same files. It runs only when asked:
 *
 * <pre>-Dsbp.probe.dirs=&lt;folder&gt;;&lt;folder&gt; -Dsbp.probe.out=&lt;file.json&gt;</pre>
 *
 * The files stay where they are; nothing about them is kept in the repository.
 */
class SbpSheetFolderProbeTest {

    @Test
    @DisplayName("шапки всех листов всех файлов названных папок — в файл для сверки")
    void headersOfFolders() throws Exception {
        String dirs = System.getProperty("sbp.probe.dirs", "");
        String out = System.getProperty("sbp.probe.out", "");
        assumeTrue(!dirs.isBlank() && !out.isBlank(), "run with -Dsbp.probe.dirs and -Dsbp.probe.out");

        SbpLoadSheetReader reader = new SbpLoadSheetReader(XlsxLimits.defaults());
        Map<String, Object> result = new LinkedHashMap<>();
        for (String dir : dirs.split(";")) {
            Path folder = Path.of(dir.strip());
            List<Path> files;
            try (Stream<Path> listed = Files.list(folder)) {
                files = listed.filter(SbpSheetFolderProbeTest::isWorkbook).sorted().toList();
            }
            for (Path file : files) {
                for (String sheet : reader.sheets(file)) {
                    String key = folder.getFileName() + "/" + file.getFileName() + " :: " + sheet;
                    result.put(key, probe(reader, file, sheet));
                }
            }
        }
        Files.writeString(
                Path.of(out),
                new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(result),
                StandardCharsets.UTF_8);
        assertThat(result).as("no xlsx file in " + dirs).isNotEmpty();
    }

    private static Map<String, Object> probe(SbpLoadSheetReader reader, Path file, String sheet) {
        Scan scan = reader.scan(file, sheet, null);
        List<List<Cell>> head = scan.window();
        Header header = SbpHeaderGuess.guess(head, scan.merges());
        Map<String, Object> one = new LinkedHashMap<>();
        one.put("lastRow", scan.lastRow());
        if (header == null) {
            one.put("header", null);
            one.put("names", List.of());
            return one;
        }
        one.put("header", List.of(header.top() + 1, header.bottom() + 1, header.left()));
        one.put("names", new ArrayList<>(SbpHeaderGuess.names(head, scan.merges(), header)));
        return one;
    }

    private static boolean isWorkbook(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return Files.isRegularFile(file) && name.endsWith(".xlsx") && !name.startsWith("~$");
    }
}
