package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.json.JsonColumns;
import com.smartup24.cms.instance.sbp.loads.SbpColumnRecord.Column;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads and writes what goes with the loads (migration V245): what the whole file belongs to, the memory of columns
 * and the counts of rows. The service sets the transaction.
 */
@Repository
public class SbpLoadExtrasRepository {

    private static final TypeReference<List<String>> TEXTS = new TypeReference<>() {};
    private static final TypeReference<List<Column>> MARKUP = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonColumns json;

    public SbpLoadExtrasRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.json = new JsonColumns(mapper, "sbp_load_keys");
    }

    /**
     * What the whole file of a load belongs to in one book.
     *
     * @param code the code of the row of the book; null — a person took the key away, and the program sets none
     * @param auto where the program found the key; null — a person set it
     */
    public record Key(
            long loadId,
            long bookId,
            @Nullable String code,
            @Nullable List<String> auto) {

        public boolean declined() {
            return code == null;
        }
    }

    /**
     * The counts of the rows of a load.
     *
     * @param totalState "none" — the file has no total; "empty" — no numbers in it; "ok"; "bad"
     * @param totalCols how many numbers of the total are compared
     * @param totalBad how many of them differ from the sum of the rows
     */
    public record Counts(int read, int loaded, int rejected, String totalState, int totalCols, int totalBad) {}

    /** The counts as they are kept: {@code stamp} tells the rows and the books they were worked out for. */
    public record StoredCounts(String stamp, Counts counts) {}

    /**
     * The keys of these loads, by the load, in the order of the books: the ones a person set or took away. A key
     * the program once found by itself is left out — what the whole file belongs to is said by a person only.
     */
    public Map<Long, List<Key>> keys(Collection<Long> loadIds) {
        Map<Long, List<Key>> byLoad = new HashMap<>();
        if (loadIds.isEmpty()) {
            return byLoad;
        }
        jdbc.sql("select load_id, ref_id, code, auto from sbp_load_keys"
                        + " where load_id in (:loads) and auto is null order by ref_id")
                .param("loads", loadIds)
                .query((rs, rowNum) -> {
                    String auto = rs.getString("auto");
                    return new Key(
                            rs.getLong("load_id"),
                            rs.getLong("ref_id"),
                            rs.getString("code"),
                            auto == null ? null : json.read(auto, TEXTS));
                })
                .list()
                .forEach(key -> byLoad.computeIfAbsent(key.loadId(), id -> new ArrayList<>())
                        .add(key));
        return byLoad;
    }

    public List<Key> keys(long loadId) {
        return keys(List.of(loadId)).getOrDefault(loadId, List.of());
    }

    /** Sets the key of a load in a book; a null code — the key is taken away by hand. */
    public void putKey(long loadId, long bookId, @Nullable String code, @Nullable List<String> auto) {
        jdbc.sql("""
                        insert into sbp_load_keys (load_id, ref_id, code, declined, auto)
                        values (:loadId, :bookId, :code, :declined, cast(:auto as jsonb))
                        on conflict (load_id, ref_id) do update
                        set code = excluded.code, declined = excluded.declined, auto = excluded.auto
                        """)
                .param("loadId", loadId)
                .param("bookId", bookId)
                .param("code", code)
                .param("declined", code == null)
                .param("auto", code == null || auto == null ? null : json.write(auto))
                .update();
    }

    /** Gives a load the keys of another one, where it has none of its own. */
    public void copyKeys(long fromLoadId, long toLoadId) {
        jdbc.sql("""
                        insert into sbp_load_keys (load_id, ref_id, code, declined, auto)
                        select :to, ref_id, code, declined, auto from sbp_load_keys where load_id = :from
                        on conflict (load_id, ref_id) do nothing
                        """).param("from", fromLoadId).param("to", toLoadId).update();
    }

    /** What was left in the columns of a header with this signature. */
    public Optional<List<Column>> memo(String signatureSha256) {
        return jdbc.sql("select columns from sbp_column_memos where signature_sha256 = :signature")
                .param("signature", signatureSha256)
                .query((rs, rowNum) -> json.read(rs.getString("columns"), MARKUP))
                .optional();
    }

    public void saveMemo(String signatureSha256, List<Column> columns, String actor) {
        jdbc.sql("""
                        insert into sbp_column_memos (signature_sha256, columns, modified_by)
                        values (:signature, cast(:columns as jsonb), :actor)
                        on conflict (signature_sha256) do update
                        set columns = excluded.columns, modified_at = now(), modified_by = excluded.modified_by
                        """)
                .param("signature", signatureSha256)
                .param("columns", json.write(columns))
                .param("actor", actor)
                .update();
    }

    /** The kept counts of these loads, by the load. */
    public Map<Long, StoredCounts> counts(Collection<Long> loadIds) {
        Map<Long, StoredCounts> byLoad = new HashMap<>();
        if (loadIds.isEmpty()) {
            return byLoad;
        }
        jdbc.sql("select load_id, stamp, read_rows, loaded_rows, rejected_rows, total_state, total_cols, total_bad"
                        + " from sbp_load_counts where load_id in (:loads)")
                .param("loads", loadIds)
                .query((rs, rowNum) -> byLoad.put(
                        rs.getLong("load_id"),
                        new StoredCounts(
                                rs.getString("stamp"),
                                new Counts(
                                        rs.getInt("read_rows"),
                                        rs.getInt("loaded_rows"),
                                        rs.getInt("rejected_rows"),
                                        rs.getString("total_state"),
                                        rs.getInt("total_cols"),
                                        rs.getInt("total_bad")))))
                .list();
        return byLoad;
    }

    /** Keeps the counts of a load; a load removed meanwhile keeps none. */
    public void saveCounts(long loadId, String stamp, Counts counts) {
        jdbc.sql("""
                        insert into sbp_load_counts (load_id, stamp, read_rows, loaded_rows, rejected_rows, total_state,
                            total_cols, total_bad)
                        select id, :stamp, :read, :loaded, :rejected, :state, :cols, :bad from sbp_loads where id = :loadId
                        on conflict (load_id) do update
                        set stamp = excluded.stamp, read_rows = excluded.read_rows, loaded_rows = excluded.loaded_rows,
                            rejected_rows = excluded.rejected_rows, total_state = excluded.total_state,
                            total_cols = excluded.total_cols, total_bad = excluded.total_bad
                        """)
                .param("loadId", loadId)
                .param("stamp", stamp)
                .param("read", counts.read())
                .param("loaded", counts.loaded())
                .param("rejected", counts.rejected())
                .param("state", counts.totalState())
                .param("cols", counts.totalCols())
                .param("bad", counts.totalBad())
                .update();
    }
}
