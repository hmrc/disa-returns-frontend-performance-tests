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

import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec
import uk.gov.hmrc.perftests.disareturns.utils.LoadSizing.userCount

import scala.concurrent.duration.DurationInt

class LoadSizingSpec extends AnyWordSpec with Matchers {

  "userCount" should {
    "match the runner fallback phase counts at supported loads" in
      Seq(2d -> 720, 5d -> 1800, 10d -> 3600).foreach { case (loadFactor, expected) =>
        userCount(
          journeyLoad = 1,
          loadFactor = loadFactor,
          rampUpTime = 1.minute,
          constantRateTime = 5.minutes,
          rampDownTime = 1.minute
        ) shouldBe expected
      }

    "match the Jenkins phase counts at supported loads" in
      Seq(2d -> 1080, 5d -> 2700, 10d -> 5400).foreach { case (loadFactor, expected) =>
        userCount(
          journeyLoad = 1,
          loadFactor = loadFactor,
          rampUpTime = 1.minute,
          constantRateTime = 8.minutes,
          rampDownTime = 1.minute
        ) shouldBe expected
      }

  }
}
