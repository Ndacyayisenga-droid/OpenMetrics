import { describe, expect, it } from "vitest";
import { csvRecords, previewImport, type CsvPreview, type Ga4Preview } from "@/components/settings/data/import-preview";

const csv = (text: string, complete = true) => previewImport("csv", text, complete) as CsvPreview;
const ga4 = (text: string, complete = true) => previewImport("ga4", text, complete) as Ga4Preview;

describe("csvRecords", () => {
  it("reads quoted fields with commas, line breaks and doubled quotes, and CRLF line ends", () => {
    // GIVEN
    const text = 'a,b\r\n"x, y","say ""hi""\nthere"\r\n';

    // WHEN
    const records = csvRecords(text, true, 10);

    // THEN
    expect(records).toEqual([
      ["a", "b"],
      ["x, y", 'say "hi"\nthere'],
    ]);
  });

  it("leaves out a last record that may be cut, unless the text is the whole file", () => {
    expect(csvRecords("a,b\n1,2\n3,", false, 10)).toEqual([["a", "b"], ["1", "2"]]);
    expect(csvRecords("a,b\n1,2\n3,4", true, 10)).toEqual([["a", "b"], ["1", "2"], ["3", "4"]]);
  });

  it("stops after the limit", () => {
    expect(csvRecords("1\n2\n3\n4\n", true, 2)).toEqual([["1"], ["2"]]);
  });
});

describe("previewImport CSV", () => {
  it("maps the documented columns and shows the first rows of a valid file", () => {
    // GIVEN a header with a byte order mark, required and optional columns
    const text = "﻿timestamp,name,visitor_id,url\n2026-12-01T10:00:00Z,pageview,v1,https://example.com/\n";

    // WHEN
    const preview = csv(text);

    // THEN
    expect(preview.problems).toEqual([]);
    expect(preview.columns).toEqual([
      { name: "timestamp", status: "required" },
      { name: "name", status: "required" },
      { name: "visitor_id", status: "required" },
      { name: "url", status: "optional" },
    ]);
    expect(preview.rows).toEqual([["2026-12-01T10:00:00Z", "pageview", "v1", "https://example.com/"]]);
  });

  it("finds unknown, duplicate and missing columns, as the import would", () => {
    // WHEN
    const preview = csv("timestamp,name,naem,name\n");

    // THEN
    expect(preview.columns.map((column) => column.status)).toEqual(["required", "required", "unknown", "duplicate"]);
    expect(preview.missing).toEqual(["visitor_id"]);
    expect(preview.problems).toEqual([
      "dataImports.previewUnknownColumns",
      "dataImports.previewDuplicateColumns",
      "dataImports.previewMissingColumns",
    ]);
  });

  it("refuses an empty file", () => {
    expect(csv("").problems).toEqual(["dataImports.previewEmpty"]);
  });

  it("shows at most five rows and skips blank lines", () => {
    const rows = Array.from({ length: 8 }, (_, i) => `2026-12-01T10:00:0${i}Z,pageview,v${i}`).join("\n\n");
    expect(csv(`timestamp,name,visitor_id\n${rows}\n`).rows).toHaveLength(5);
  });
});

describe("previewImport GA4", () => {
  const event = (fields: Record<string, unknown>) => JSON.stringify(fields);

  it("shows each event's name, time and page, and which ones the import skips", () => {
    // GIVEN
    const text = [
      event({
        event_name: "page_view",
        event_timestamp: "1764583200000000",
        user_pseudo_id: "123.456",
        event_params: [{ key: "page_location", value: { string_value: "https://example.com/" } }],
      }),
      event({ event_name: "session_start", event_timestamp: "1764583200000000", user_pseudo_id: "123.456" }),
      event({ event_name: "purchase", event_timestamp: "1764583200000000" }),
    ].join("\n");

    // WHEN
    const preview = ga4(text);

    // THEN
    expect(preview.problems).toEqual([]);
    expect(preview.rows).toEqual([
      { name: "page_view", time: "2025-12-01T10:00:00.000Z", url: "https://example.com/", skipped: false },
      { name: "session_start", time: "2025-12-01T10:00:00.000Z", url: "", skipped: true },
      // Without user_pseudo_id the event was sent without consent.
      { name: "purchase", time: "2025-12-01T10:00:00.000Z", url: "", skipped: true },
    ]);
  });

  it("names the rows that are not JSON objects, such as a CSV file chosen as GA4", () => {
    const preview = ga4("timestamp,name,visitor_id\n[1]\n");
    expect(preview.invalidRows).toEqual([1, 2]);
    expect(preview.problems).toEqual(["dataImports.previewNotJson"]);
  });

  it("does not read a last line that may be cut", () => {
    const preview = ga4(`${event({ event_name: "a", user_pseudo_id: "1" })}\n{"event_na`, false);
    expect(preview.rows.map((row) => row.name)).toEqual(["a"]);
    expect(preview.problems).toEqual([]);
  });

  it("refuses an empty file", () => {
    expect(ga4("\n").problems).toEqual(["dataImports.previewEmpty"]);
  });
});
