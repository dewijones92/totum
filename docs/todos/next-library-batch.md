---
title: What the next library batch should take along
kind: todo
status: open
updated: 2026-12-25
---

# What the next library batch should take along

Small version changes that Renovate has not raised, or that are not worth a pull request of their own.

- **Two CI runners are still on Ubuntu 24.04**, where the rest are on 26.04: `ubuntu-24.04` for amd64 and `ubuntu-24.04-arm` for
  arm64 in the image matrix of `.github/workflows/aerarium.yml` (to `ubuntu-26.04` and `ubuntu-26.04-arm`). Take them along with
  the next real change to Aerarium, not alone: that job runs on main only, and a change to its file publishes a new image and
  deploys it to the Pi. They are matrix values, which Renovate does not list, so change them by hand.
