package com.smartup24.cms.instance.sbp.merge;

import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import com.smartup24.cms.instance.sbp.merge.SbpMergeViews.Usage;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.FileKey;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.LinkColumn;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.LoadColumns;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.Memo;
import com.smartup24.cms.instance.sbp.merge.SbpRefMergeRepository.Report;
import com.smartup24.cms.instance.sbp.reports.SbpReportRepoint;
import com.smartup24.cms.instance.sbp.reports.SbpReportSpec.Spec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Everything that points at the book taken away — columns of loads, memories of headers, keys of files, saved reports: counted, and turned to the book that stays when the merge is made. */
final class SbpRefMergeUsage {

    private final SbpRefMergeRepository store;

    SbpRefMergeUsage(SbpRefMergeRepository store) {
        this.store = store;
    }

    Usage usage(SbpRefMergePlan plan, String kindKey, boolean write) {
        Map<Long, Long> roleIds = new HashMap<>();
        plan.roles().forEach(role -> {
            if (role.mergedInto() != null) {
                roleIds.put(role.id(), role.mergedInto());
            }
        });
        Map<String, String> columnKeys = new HashMap<>();
        plan.columns()
                .forEach(column ->
                        columnKeys.put(column.sourceKey(), Objects.requireNonNullElse(column.targetKey(), "0")));
        return usage(plan, kindKey, write, roleIds, columnKeys, "");
    }

    /**
     * Counts — and, with {@code write}, rewrites — everything outside the books that names the absorbed book: the
     * columns of loads and of the memory of columns, the keys of whole files, the saved reports.
     */
    Usage usage(
            SbpRefMergePlan plan,
            String kindKey,
            boolean write,
            Map<Long, Long> roleIds,
            Map<String, String> columnKeys,
            String actor) {
        long keepId = plan.kept().ref().id();
        long absorbId = plan.absorbed().ref().id();
        // The link columns that tied the two books to each other are gone once the books are one.
        Set<String> goneHops = new HashSet<>();
        if (plan.keptLink() != null) {
            goneHops.add(plan.keptLink().key());
        }
        if (plan.absorbedLink() != null) {
            goneHops.add(plan.absorbedLink().key());
        }
        int loads = 0;
        for (LoadColumns load : store.loads()) {
            List<Column> turned =
                    SbpMergeLinks.turned(load.columns(), keepId, absorbId, kindKey, roleIds, columnKeys, goneHops);
            if (turned != null) {
                loads++;
                if (write) {
                    store.saveLoad(load.id(), turned, actor);
                }
            }
        }
        int memos = 0;
        for (Memo memo : store.memos()) {
            List<Column> turned =
                    SbpMergeLinks.turned(memo.columns(), keepId, absorbId, kindKey, roleIds, columnKeys, goneHops);
            if (turned != null) {
                memos++;
                if (write) {
                    store.saveMemo(memo.signature(), turned, actor);
                }
            }
        }
        List<FileKey> keys = store.keys(absorbId);
        if (write) {
            moveKeys(plan, keys);
        }
        SbpReportRepoint.Change change = new SbpReportRepoint.Change(
                absorbId, keepId, roleIds, code -> code == null ? null : plan.codeAfter(code), columnKeys, goneHops);
        int reports = 0;
        for (Report report : store.reports()) {
            Spec turned = SbpReportRepoint.apply(report.spec(), change);
            if (turned != report.spec()) {
                reports++;
                if (write) {
                    store.saveReport(report.id(), turned);
                }
            }
        }
        return new Usage(loads, memos, keys.size(), reports, bookColumns(keepId, absorbId));
    }

    /** The keys of whole files move from the absorbed book to the kept one. */
    private void moveKeys(SbpRefMergePlan plan, List<FileKey> keys) {
        long keepId = plan.kept().ref().id();
        long absorbId = plan.absorbed().ref().id();
        for (FileKey key : keys) {
            // Only a key a person set at the kept book stands in the way: one the program once found there
            // is read by nobody and gives its place up.
            if (store.hasKey(key.loadId(), keepId)) {
                store.dropKey(key.loadId(), absorbId);
                continue;
            }
            store.dropFoundKey(key.loadId(), keepId);
            String code = key.code();
            String after = code == null ? null : plan.codeAfter(code);
            store.moveKey(key.loadId(), absorbId, keepId, after == null ? code : after);
        }
    }

    /** The columns of other books that point at the absorbed book. */
    private List<String> bookColumns(long keepId, long absorbId) {
        List<String> bookColumns = new ArrayList<>();
        for (LinkColumn link : store.linksTo(absorbId)) {
            if (!link.hidden() && !link.archived() && link.refId() != keepId && link.refId() != absorbId) {
                bookColumns.add("«" + link.refName() + "» · «" + link.name() + "»");
            }
        }
        return bookColumns;
    }
}
