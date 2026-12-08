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

object LoadSizing {

  final case class AllocatedReferences(
    fileUpload: Vector[String],
    nilReturn: Vector[String]
  )

  private val noLoad          = 0.0001d
  private val firstZReference = 800000
  private val namespaceSize   = 200000

  def userCount(
    smoke: Boolean,
    journeyLoad: Double,
    loadFactor: Double,
    rampUpTime: FiniteDuration,
    constantRateTime: FiniteDuration,
    rampDownTime: FiniteDuration
  ): Int =
    if (smoke) 1
    else {
      require(journeyLoad >= 0, "journeyLoad must not be negative")
      require(loadFactor >= 0, "loadFactor must not be negative")

      val configuredRate = journeyLoad * loadFactor
      val rate           =
        if ((constantRateTime.toSeconds * configuredRate).toInt < 1)
          1d / (constantRateTime.toSeconds - 1)
        else configuredRate

      val rampUpUsers   = ((noLoad + (rate - noLoad) / 2) * rampUpTime.toSeconds).toLong
      val constantUsers = (constantRateTime.toSeconds * rate).round
      val rampDownUsers = ((rate + (noLoad - rate) / 2) * rampDownTime.toSeconds).toLong
      Math.toIntExact(rampUpUsers + constantUsers + rampDownUsers)
    }

  def allocate(fileUploadCount: Int, nilReturnCount: Int): AllocatedReferences = {
    require(fileUploadCount >= 0, "fileUploadCount must not be negative")
    require(nilReturnCount >= 0, "nilReturnCount must not be negative")

    val total = fileUploadCount.toLong + nilReturnCount.toLong
    require(
      total <= namespaceSize,
      s"Required $total Z-references exceed the $namespaceSize available references"
    )

    val references = Vector.tabulate(total.toInt)(index => f"Z${firstZReference + index}%06d")

    AllocatedReferences(
      fileUpload = references.take(fileUploadCount),
      nilReturn = references.drop(fileUploadCount)
    )
  }
}
