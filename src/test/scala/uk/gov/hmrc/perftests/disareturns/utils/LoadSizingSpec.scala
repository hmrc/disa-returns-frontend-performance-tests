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
import uk.gov.hmrc.perftests.disareturns.utils.LoadSizing.{allocate, userCount}

import scala.concurrent.duration.DurationInt

class LoadSizingSpec extends AnyWordSpec with Matchers {

  "userCount" should {
    "match the runner fallback phase counts at supported loads" in
      Seq(2d -> 720, 5d -> 1800, 10d -> 3600).foreach { case (loadFactor, expected) =>
        userCount(
          smoke = false,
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
          smoke = false,
          journeyLoad = 1,
          loadFactor = loadFactor,
          rampUpTime = 1.minute,
          constantRateTime = 8.minutes,
          rampDownTime = 1.minute
        ) shouldBe expected
      }

    "allocate one user for smoke" in {
      userCount(
        smoke = true,
        journeyLoad = 1,
        loadFactor = 10,
        rampUpTime = 1.minute,
        constantRateTime = 8.minutes,
        rampDownTime = 1.minute
      ) shouldBe 1
    }
  }

  "allocate" should {
    "allocate distinct six-digit references at the 1000 percent Jenkins load" in {
      val allocated = allocate(fileUploadCount = 16200, nilReturnCount = 16200)
      val all       = allocated.fileUpload ++ allocated.nilReturn

      all.forall(_.matches("Z[89][0-9]{5}")) shouldBe true
      all.distinct                             should have size 32400
    }

    "reject namespace overflow" in {
      val error = intercept[IllegalArgumentException](
        allocate(fileUploadCount = 200000, nilReturnCount = 1)
      )
      error.getMessage should include("exceed the 200000 available references")
    }

    "support smoke allocations" in {
      val allocated = allocate(fileUploadCount = 1, nilReturnCount = 1)

      allocated.fileUpload shouldBe Vector("Z800000")
      allocated.nilReturn  shouldBe Vector("Z800001")
    }

    "allocate the last available reference without spilling into seven digits" in {
      allocate(fileUploadCount = 199999, nilReturnCount = 1).nilReturn shouldBe Vector("Z999999")
    }
  }
}
