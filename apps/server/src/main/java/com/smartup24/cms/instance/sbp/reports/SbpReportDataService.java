package com.smartup24.cms.instance.sbp.reports;

import com.smartup24.cms.instance.sbp.loads.SbpBooks;
import com.smartup24.cms.instance.sbp.loads.SbpLoadColumnsService;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository;
import com.smartup24.cms.instance.sbp.loads.SbpLoadExtrasRepository.Key;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRepository.Load;
import com.smartup24.cms.instance.sbp.loads.SbpLoadRowRepository;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Snapshot;
import com.smartup24.cms.instance.sbp.reports.SbpReportData.Source;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reads what reports are counted from — the loaded loads with their rows and the reference books — and keeps the
 * ribbon built of them while nothing changes: a report is counted anew on every change of its layout, and reading
 * the rows of every load each time would be the slow part. The state of the loads and the books is told by two
 * digests: another digest of the data means the ribbon is built again; another digest of the names alone (a book
 * or a role renamed, a role added, the roles switched) means only the books are read again — the rows of the loads
 * are not.
 */
@Service
public class SbpReportDataService {

    private static final Logger log = LoggerFactory.getLogger(SbpReportDataService.class);
    private static final int PAGE = 500;

    private final SbpLoadRepository loads;
    private final SbpLoadRowRepository rows;
    private final SbpLoadExtrasRepository extras;
    private final SbpLoadColumnsService columns;
    private final SbpReportRepository reports;
    private final ZoneId zone = ZoneId.systemDefault();

    private @Nullable Snapshot kept;
    private long builds;

    public SbpReportDataService(
            SbpLoadRepository loads,
            SbpLoadRowRepository rows,
            SbpLoadExtrasRepository extras,
            SbpLoadColumnsService columns,
            SbpReportRepository reports) {
        this.loads = loads;
        this.rows = rows;
        this.extras = extras;
        this.columns = columns;
        this.reports = reports;
    }

    /** The loads, the books and the ribbon as they stand now. */
    synchronized Snapshot snapshot() {
        String dataStamp = reports.dataStamp();
        String stamp = dataStamp + ":" + reports.namesStamp();
        Snapshot known = kept;
        if (known != null && known.stamp().equals(stamp)) {
            return known;
        }
        long started = System.nanoTime();
        if (known != null && known.dataStamp().equals(dataStamp)) {
            Snapshot renamed = known.renamed(stamp, columns.books());
            kept = renamed;
            log.info(
                    "sbp_report_names loads={} ms={}",
                    renamed.sources().size(),
                    (System.nanoTime() - started) / 1_000_000);
            return renamed;
        }
        builds++;
        SbpBooks books = columns.books();
        List<Load> loaded = loadedLoads();
        List<Long> ids = loaded.stream().map(Load::id).toList();
        Map<Long, List<Key>> keys = extras.keys(ids);
        List<Source> sources = new ArrayList<>();
        Map<Long, List<Row>> rowsOf = new HashMap<>();
        for (Load load : loaded) {
            sources.add(Source.of(load, keys.getOrDefault(load.id(), List.of()), books));
            rowsOf.put(load.id(), rows.rows(load.id()));
        }
        Snapshot fresh = Snapshot.of(stamp, dataStamp, books, sources, rowsOf, zone);
        kept = fresh;
        log.info(
                "sbp_report_data loads={} entries={} ms={}",
                sources.size(),
                fresh.lenta().rows.size(),
                (System.nanoTime() - started) / 1_000_000);
        return fresh;
    }

    /** How many times the rows of the loads were read and the ribbon built since the start. */
    synchronized long builds() {
        return builds;
    }

    /** The loaded loads, the newest loaded first. */
    private List<Load> loadedLoads() {
        List<Load> loaded = new ArrayList<>();
        Long before = null;
        while (true) {
            List<Load> page = loads.page(before, PAGE);
            for (Load load : page) {
                if (!load.draft()) {
                    loaded.add(load);
                }
            }
            if (page.size() < PAGE) {
                break;
            }
            before = page.getLast().id();
        }
        loaded.sort(Comparator.comparing(SbpReportDataService::when)
                .reversed()
                .thenComparing(Comparator.comparingLong(Load::id).reversed()));
        return loaded;
    }

    private static Instant when(Load load) {
        Instant loadedAt = load.loadedAt();
        return loadedAt == null ? load.modifiedAt() : loadedAt;
    }
}
