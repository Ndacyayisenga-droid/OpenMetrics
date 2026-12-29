# Automatic events

The script can track some common things for you. Each one is **off** until you add its attribute to the script tag;
the snippet the app shows has none of them.

```html
<script defer src="…" data-key="om_pk_YOUR_KEY"
  data-outbound data-downloads data-404 data-scroll></script>
```

| Attribute | Event | When it is sent |
| --- | --- | --- |
| `data-outbound` | `outbound_link` | A visitor clicks a link to another host, including another subdomain of yours. Property `url`: the link's address without query or hash. |
| `data-downloads` | `file_download` | A visitor clicks a link to a file. Property `url`, as above. Limit it to some types with `data-downloads="pdf,zip,csv"`. A file on another host counts as a download, not as an outbound link. |
| `data-404` | `404` | The page was answered with "404 Not Found". Property `path`. Works in Chrome, Edge and Firefox, not Safari. |
| `data-scroll` | `scroll_depth` | The visitor leaves a page they scrolled. Property `depth`: 25, 50, 75 or 100 (the deepest quarter of the page seen). Nothing is sent for a page that was not scrolled, or scrolled less than a quarter. |

Without a value, `data-downloads` tracks these file types: pdf, zip, gz, 7z, rar, dmg, exe, msi, pkg, deb, apk, csv,
xlsx, docx, pptx, txt, epub, mp3, mp4 and mov.

With a package, use the options `outbound`, `downloads`, `notFound` and `scroll` instead.

These are ordinary custom events: they appear on the **Events** page and count as **Custom events**. A visit with one
of them is not a bounce, and a `scroll_depth` sent when the visitor leaves makes the visit longer. Reports → Engagement
also shows the average [scroll depth](../use/metrics.md#scroll-depth) of each page.

!!! tip "404 pages in single-page apps"
    Apps that show their own "not found" page can send the event themselves:
    `openmetrics.track("404", { path: location.pathname })`.
