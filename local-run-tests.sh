#!/usr/bin/env bash
set -euo pipefail

sbt scalafmtCheckAll scalafmtSbtCheck

sbt -DrunLocal=true "Gatling / testOnly uk.gov.hmrc.perftests.disareturns.DisaReturnsSimulation"
