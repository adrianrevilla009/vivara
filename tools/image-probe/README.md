# image-probe

The smallest image Vivara builds. It proves the chain from Jib to admission
(build, scan, SBOM, signature, Kyverno) without a real service, and gives the
`cluster-smoke` workflow a signed image to admit. It holds no product code.

A module becomes an image by setting one property in its POM:
`<image.name>my-service</image.name>`. See ADR 0006.
