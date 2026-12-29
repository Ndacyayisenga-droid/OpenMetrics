import type { MessageKey } from "@/lib/messages";
import { DOCS } from "@/lib/docs";
import type { Framework } from "@/lib/search-params";
import { packageSnippets, serverSnippet, trackingSnippets, type SnippetConfig, type SnippetOptions } from "@/lib/tracking-snippet";

// Guided onboarding (docs/ARCHITECTURE.md, C3): the steps for installing the script with one framework, with the
// site's tracking key filled in. The script-tag variants come first, because they carry the integrity hash and the
// site's settings (data-dnt); the npm packages are the alternative for apps that bundle their dependencies.

/** One step of a guide: what to do, and the code for it, if any. */
export interface GuideStep {
  text: MessageKey;
  /** Code to copy, with the site's key in it. */
  code?: string;
  /** What the code is, for screen readers and the copy button's context. */
  codeLabel?: string;
}

/** How to install the script with one framework. */
export interface FrameworkGuide {
  framework: Framework;
  steps: GuideStep[];
  /** The page of the documentation site (docs.ts, DOCS) with more about this framework. */
  docs: string;
}

/** The picker's label of each framework. */
export const FRAMEWORK_LABELS: Record<Framework, MessageKey> = {
  html: "onboarding.framework.html",
  react: "onboarding.framework.react",
  next: "onboarding.framework.next",
  vue: "onboarding.framework.vue",
  cms: "onboarding.framework.cms",
  server: "onboarding.framework.server",
};

/** Where the snippets load the script and send events, and where the packages and the server SDK send them. */
export interface GuideConfig {
  snippet: SnippetConfig;
  options: SnippetOptions;
  /** The origin the npm packages and `@openmetrics/node` send to (`packageApiUrl`). */
  api: string;
}

/** The steps for installing the script with `framework`, carrying the tracking key `key`. */
export function frameworkGuide(framework: Framework, key: string, { snippet, options, api }: GuideConfig): FrameworkGuide {
  const tags = Object.fromEntries(trackingSnippets(key, snippet, options).map(({ id, code }) => [id, code]));
  const packages = Object.fromEntries(packageSnippets(key, api).map(({ id, code }) => [id, code]));
  switch (framework) {
    case "html":
      return {
        framework,
        steps: [
          { text: "onboarding.guide.html.paste", code: tags.html, codeLabel: "HTML" },
          { text: "onboarding.guide.html.deploy" },
        ],
        docs: DOCS.snippet,
      };
    case "react":
      return {
        framework,
        steps: [
          { text: "onboarding.guide.react.component", code: tags.react, codeLabel: "React" },
          { text: "onboarding.guide.react.render" },
          { text: "onboarding.guide.npm", code: packages["npm-react"], codeLabel: "React, npm" },
        ],
        docs: DOCS.singlePageApps,
      };
    case "next":
      return {
        framework,
        steps: [
          { text: "onboarding.guide.next.layout", code: tags.next, codeLabel: "Next.js" },
          { text: "onboarding.guide.npm", code: packages["npm-next"], codeLabel: "Next.js, npm" },
        ],
        docs: DOCS.frameworks,
      };
    case "vue":
      return {
        framework,
        steps: [
          { text: "onboarding.guide.vue.main", code: tags.vue, codeLabel: "Vue" },
          { text: "onboarding.guide.npm", code: packages["npm-vue"], codeLabel: "Vue, npm" },
        ],
        docs: DOCS.singlePageApps,
      };
    case "cms":
      return {
        framework,
        steps: [
          { text: "onboarding.guide.cms.wordpress", code: tags.wordpress, codeLabel: "WordPress" },
          { text: "onboarding.guide.cms.other", code: tags.html, codeLabel: "HTML" },
        ],
        docs: DOCS.snippet,
      };
    case "server":
      return {
        framework,
        steps: [
          { text: "onboarding.guide.server.key" },
          { text: "onboarding.guide.server.send", code: serverSnippet(key, api), codeLabel: "Node.js" },
          { text: "onboarding.guide.server.browser" },
        ],
        docs: DOCS.server,
      };
  }
}
