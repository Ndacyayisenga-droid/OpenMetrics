/**
 * The values of a chart as a table for screen readers. The chart itself shows them as a picture, and its tooltips need
 * a pointer or the arrow keys; this table reads them out in order. The first cell of each row is its header (the date
 * or month).
 */
export function ChartDataTable({
  caption,
  columns,
  rows,
}: {
  caption: string;
  columns: readonly string[];
  rows: readonly (readonly string[])[];
}) {
  return (
    // The wrapper hides the table: overflow does not clip a table itself, so a wide one would widen the page.
    <div className="sr-only">
      <table>
      <caption>{caption}</caption>
      <thead>
        <tr>
          {columns.map((column) => (
            <th key={column} scope="col">
              {column}
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {rows.map(([header, ...cells]) => (
          <tr key={header}>
            <th scope="row">{header}</th>
            {cells.map((cell, i) => (
              <td key={columns[i + 1]}>{cell}</td>
            ))}
          </tr>
        ))}
      </tbody>
      </table>
    </div>
  );
}
