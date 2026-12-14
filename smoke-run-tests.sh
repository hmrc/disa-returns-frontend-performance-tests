#!/usr/bin/env bash
set -euo pipefail

sbt -DrunLocal=true -Dperftest.runSmokeTest=true \
  "Gatling / testOnly uk.gov.hmrc.perftests.disareturns.DisaReturnsSimulation"
