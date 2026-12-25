import { operationExamples } from "@openmetrics/api-client";
import { describe, expect, it } from "vitest";
import { STATS_OPERATIONS } from "@/components/docs/stats-api";

describe("the Stats API reference", () => {
  it("lists every operation of the contract that secret API keys may call, with its path", () => {
    const inContract = Object.entries(operationExamples)
      .filter(([, operation]) => operation.apiKey)
      .map(([id, operation]) => [id, operation.path]);

    expect(STATS_OPERATIONS.map((operation) => [operation.id, operation.path]).sort()).toEqual(inContract.sort());
  });

  it("lists GET operations only", () => {
    for (const operation of STATS_OPERATIONS) {
      expect(operationExamples[operation.id].method, operation.id).toBe("get");
    }
  });
});
