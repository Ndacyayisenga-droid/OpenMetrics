import { operationExamples } from "@openmetrics/api-client";
import { describe, expect, it } from "vitest";
import { STATS_OPERATIONS } from "@/components/docs/stats-api";

describe("the Stats API reference", () => {
  it("lists every Stats operation of the contract that secret API keys may call, with its path", () => {
    const inContract = Object.entries(operationExamples)
      .filter(([, operation]) => operation.apiKey && operation.path.includes("/stats/"))
      .map(([id, operation]) => [id, operation.path]);

    expect(STATS_OPERATIONS.map((operation) => [operation.id, operation.path]).sort()).toEqual(inContract.sort());
  });

  it("leaves out only the event schema reads, which the openmetrics CLI documents", () => {
    const others = Object.entries(operationExamples)
      .filter(([, operation]) => operation.apiKey && !operation.path.includes("/stats/"))
      .map(([id]) => id);

    expect(others.sort()).toEqual(["getEventSchema", "getEventSchemaVersion", "listEventSchemaVersions", "listEventSchemas"]);
  });

  it("lists GET operations only", () => {
    for (const operation of STATS_OPERATIONS) {
      expect(operationExamples[operation.id].method, operation.id).toBe("get");
    }
  });
});
