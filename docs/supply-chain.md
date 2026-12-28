# Supply chain: SBOMs and signatures

Every image that CI publishes from `main` (`openmetrics-backend`, `openmetrics-web` and `openmetrics-website` on
GHCR) comes with a software bill of materials and two signed attestations. Anyone can therefore check which commit and
workflow built an image, and what is inside it. The composite action
[`.github/actions/publish-image`](../.github/actions/publish-image/action.yml) does this for each image:

| What | How | Where |
| --- | --- | --- |
| SBOM | [syft](https://github.com/anchore/syft) lists every package in the image (Alpine packages, the backend's jars, the web app's Node modules) as CycloneDX JSON | The run's artifacts (`sbom-<image>.cdx.json`, 90 days), and inside the SBOM attestation |
| Build provenance | [SLSA provenance](https://slsa.dev/provenance): the repository, commit, workflow and run that built the image | GitHub's attestations of the repository, and next to the image in GHCR |
| SBOM attestation | The SBOM, bound to the image's digest | The same places |

Both attestations are signed with the workflow's own short-lived identity through Sigstore (GitHub's artifact
attestations): there is no signing key to keep or leak. The signature names the workflow file and the branch it ran
on, so an image built anywhere else, or from another branch, does not verify.

The backend's jar also carries its own CycloneDX SBOM of the Maven dependencies
(`META-INF/sbom/application.cdx.json`, from the `cyclonedx-maven-plugin`). The npm packages are published with npm
provenance ([release.yml](../.github/workflows/release.yml)).

## Checks before deploying

The staging job verifies each image of the commit before it moves the `staging` tag: build provenance from `ci.yml`
on `main` of this repository, and an SBOM attestation. If either is missing or does not match, staging is not
deployed. Production's deploy pulls images by commit SHA from the same registry ([production.md](production.md)).

## Verifying an image yourself

With the GitHub CLI, signed in:

```bash
image=oci://ghcr.io/ndacyayisenga-droid/openmetrics-web:<commit SHA>
gh attestation verify "$image" --repo Ndacyayisenga-droid/OpenMetrics \
  --signer-workflow Ndacyayisenga-droid/OpenMetrics/.github/workflows/ci.yml --source-ref refs/heads/main
# The SBOM, as JSON:
gh attestation verify "$image" --repo Ndacyayisenga-droid/OpenMetrics \
  --predicate-type https://cyclonedx.org/bom --format json --jq '.[0].verificationResult.statement.predicate'
```

To find out whether a newly announced vulnerability affects a running version, search that version's SBOM for the
package. Trivy already scans every image in CI and fails on critical vulnerabilities that have a fix (the image jobs in
[ci.yml](../.github/workflows/ci.yml)).
