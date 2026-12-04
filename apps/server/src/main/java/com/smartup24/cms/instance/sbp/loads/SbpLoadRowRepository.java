package com.smartup24.cms.instance.sbp.loads;

import com.smartup24.cms.instance.common.json.JsonColumns;
import com.smartup24.cms.instance.sbp.loads.SbpSheet.Cell;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Row;
import com.smartup24.cms.instance.sbp.loads.SbpTotals.Why;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Reads and writes the rows of a load (migration V244). The service sets the transaction. */
@Repository
public class SbpLoadRowRepository {

    /** How many rows go to the database in one statement. */
    static final int CHUNK = 500;

    private static final TypeReference<List<@Nullable Cell>> CELLS = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonColumns json;

    public SbpLoadRowRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.json = new JsonColumns(mapper, "sbp_load_rows");
    }

    /** A row as it goes to the database. */
    private record Stored(
            int rowNo, boolean total, @Nullable Why why, int cut, List<@Nullable Cell> cells) {}

    /** Keeps the rows of a load, the rows of totals and of the other cuts too. */
    public void insert(long loadId, List<Row> rows) {
        for (int from = 0; from < rows.size(); from += CHUNK) {
            List<Stored> chunk = new ArrayList<>();
            for (Row row : rows.subList(from, Math.min(rows.size(), from + CHUNK))) {
                chunk.add(new Stored(row.rowNo, row.total, row.why, row.cut, Arrays.asList(row.cells)));
            }
            jdbc.sql("""
                            insert into sbp_load_rows (load_id, row_no, total, why, cut, cells)
                            select :loadId, r."rowNo", r.total, r.why, r.cut, r.cells
                            from jsonb_to_recordset(cast(:rows as jsonb))
                              as r("rowNo" integer, total boolean, why jsonb, cut integer, cells jsonb)
                            """)
                    .param("loadId", loadId)
                    .param("rows", json.write(chunk))
                    .update();
        }
    }

    /** The rows of a load in the order of the sheet. */
    public List<Row> rows(long loadId) {
        return jdbc.sql("select row_no, total, why, cut, cells from sbp_load_rows where load_id = :loadId"
                        + " order by row_no")
                .param("loadId", loadId)
                .query(this::map)
                .list();
    }

    private Row map(ResultSet rs, int rowNum) throws SQLException {
        List<@Nullable Cell> cells = json.read(rs.getString("cells"), CELLS);
        Row row = new Row(rs.getInt("row_no"), cells.toArray(new Cell[0]));
        row.total = rs.getBoolean("total");
        String why = rs.getString("why");
        row.why = why == null ? null : json.read(why, Why.class);
        row.cut = rs.getInt("cut");
        return row;
    }
}
