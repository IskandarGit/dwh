/**
 * Module {@code sbp}: the path "reference books, data, reports" of a department that works with files.
 *
 * <p>Reference books are defined by a person on the screen — a name, own columns of several kinds, links to other
 * books, rows — so they live in the module's own tables ({@code sbp_refs}, {@code sbp_ref_cols},
 * {@code sbp_ref_rows}) behind its own API {@code /api/v1/sbp/refs}, not as entity declarations: the code of a row is
 * free text of the department (Cyrillic, leading zeros), and its name may repeat. A book is never deleted, it goes to
 * the archive; a column is never deleted, it is hidden and keeps its values. The checks — the code and its padding
 * with zeros, a unique code, no rows that differ by the code alone, links to rows that exist — run on the server.
 */
package com.smartup24.cms.instance.sbp;
