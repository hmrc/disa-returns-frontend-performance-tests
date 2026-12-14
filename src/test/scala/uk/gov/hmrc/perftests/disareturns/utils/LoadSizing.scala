/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.perftests.disareturns.utils

import scala.concurrent.duration.FiniteDuration
import io.gatling.core.Predef._
import io.gatling.core.controller.inject.open.OpenInjectionSupport

object LoadSizing {

  private val noLoad = 0.0001d

  def userCount(
    journeyLoad: Double,
    loadFactor: Double,
    rampUpTime: FiniteDuration,
    constantRateTime: FiniteDuration,
    rampDownTime: FiniteDuration
  ): Int = {
    require(journeyLoad >= 0 && journeyLoad.isFinite, "journeyLoad must be finite and not negative")
    require(loadFactor >= 0 && loadFactor.isFinite, "loadFactor must be finite and not negative")
    require(constantRateTime.toSeconds > 1, "The constant duration must exceed one second")

    val configuredRate = journeyLoad * loadFactor
    val rate           =
      if ((constantRateTime.toSeconds * configuredRate).toInt < 1)
        1d / (constantRateTime.toSeconds - 1)
      else configuredRate

    // Count the same ramp/steady/ramp steps the runner injects, using Gatling's
    // own rounding. This allocates enough unique sessions before measurement;
    // the steps here are counted only, not used to drive the simulation.
    val steps = List(
      rampUsersPerSec(noLoad).to(rate).during(rampUpTime),
      constantUsersPerSec(rate).during(constantRateTime),
      rampUsersPerSec(rate).to(noLoad).during(rampDownTime)
    )
    Math.toIntExact(OpenInjectionSupport.OpenInjectionProfileFactory.profile(steps).totalUserCount.get)
  }
}
