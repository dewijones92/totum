---
title: What the next library batch should take along
kind: todo
status: open
updated: 2026-12-25
---

# What the next library batch should take along

Small version changes that Renovate has not raised, or that are not worth a pull request of their own.

- **Three CI runners are still on Ubuntu 24.04**, where the rest are on 26.04: `ubuntu-24.04` for amd64 and `ubuntu-24.04-arm` for
  arm64 in the image matrix of `.github/workflows/aerarium.yml`, and `ubuntu-24.04-arm` for "Image builds and starts" in
  `.github/workflows/ship-check.yml`. Renovate sees only the last of these: the
  other two are matrix values, which its dashboard does not list, so change those by hand.
