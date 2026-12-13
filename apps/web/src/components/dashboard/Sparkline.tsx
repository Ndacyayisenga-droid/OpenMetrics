"use client";

import { useId } from "react";
import { Area, AreaChart, ResponsiveContainer, YAxis } from "recharts";

export function Sparkline({ data, color }: { data: number[]; color: string }) {
  const gradientId = `spark-${useId().replace(/:/g, "")}`;
  const points = data.map((value, index) => ({ index, value }));

  return (
    <div className="h-10 w-full compact:h-8" aria-hidden>
      <ResponsiveContainer width="100%" height="100%" initialDimension={{ width: 240, height: 44 }}>
        <AreaChart
          data={points}
          margin={{ top: 2, right: 0, bottom: 0, left: 0 }}
          // Decorative: keep the chart out of the tab order (it sits inside aria-hidden).
          accessibilityLayer={false}
        >
          <defs>
            <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor={color} stopOpacity={0.18} />
              <stop offset="100%" stopColor={color} stopOpacity={0.02} />
            </linearGradient>
          </defs>
          <YAxis hide domain={["dataMin - 4", "dataMax + 1"]} />
          <Area
            type="monotone"
            dataKey="value"
            stroke={color}
            strokeWidth={1.5}
            fill={`url(#${gradientId})`}
            isAnimationActive={false}
          />
        </AreaChart>
      </ResponsiveContainer>
    </div>
  );
}
