# Automatic events

The script can track some common things for you. Each one is **off** until you add its attribute to the script tag.

```html
<script defer src="…" data-key="om_pk_YOUR_KEY"
  data-outbound data-downloads data-404 data-scroll></script>
```

| Attribute | Event | When it is sent |
| --- | --- | --- |
| `data-outbound` | `outbound_link` | A visitor clicks a link to another website. Property `url`: the link's address without query or hash. |
| `data-downloads` | `file_download` | A visitor clicks a link to a file (PDF, ZIP, CSV, DOCX, MP4 and more). Limit it to some types with `data-downloads="pdf,zip,csv"`. |
| `data-404` | `404` | The page was answered with "404 Not Found". Property `path`. Works in Chrome, Edge and Firefox, not Safari. |
| `data-scroll` | `scroll_depth` | The visitor leaves a page they scrolled. Property `depth`: 25, 50, 75 or 100 (percent of the page seen). |

With a package, use the options `outbound`, `downloads`, `notFound` and `scroll` instead.

These are ordinary custom events: they appear on the **Events** page, and a visit with one of them is not a bounce.

!!! tip "404 pages in single-page apps"
    Apps that show their own "not found" page can send the event themselves:
    `openmetrics.track("404", { path: location.pathname })`.
