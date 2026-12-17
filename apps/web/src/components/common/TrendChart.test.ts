import { describe, expect, it } from "vitest";
import { niceTicks } from "@/components/common/TrendChart";

describe("niceTicks", () => {
  it.each([
    [1_154, [0, 500, 1000, 1500, 2000]],
    [400_000, [0, 100_000, 200_000, 300_000, 400_000]],
    [37, [0, 10, 20, 30, 40]],
    [7, [0, 2, 4, 6, 8]],
    [0, [0, 1, 2, 3, 4]],
  ])("reaches %d in four round steps", (max, ticks) => {
    expect(niceTicks(max)).toEqual(ticks);
  });
});
