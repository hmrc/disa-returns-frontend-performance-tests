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

import com.typesafe.config.Config
import uk.gov.hmrc.performance.conf.Configuration

import scala.jdk.CollectionConverters._
import scala.util.Random

object VolumeWorkload extends Configuration {
  sealed abstract class Role(val name: String, val firstReference: Int)
  case object IsaManager extends Role("isa-manager", 800000)
  case object Agent extends Role("agent", 900000)

  def role(value: String): Role = value match {
    case "isa-manager" => IsaManager
    case "agent"       => Agent
    case other         => throw new IllegalArgumentException(s"Unknown workload role '$other'; use isa-manager or agent")
  }

  sealed abstract class Format(val extension: String, val contentType: String)
  case object Csv extends Format("csv", "text/csv")
  case object Xlsx extends Format("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")

  case class File(rows: Int, format: Format) {
    require(rows > 0, "File rows must be positive")
  }
  case class Submission(zReference: String, file: Option[File])

  private case class Profile(rows: Int, weight: Int)

  private def profiles(config: Config): Vector[Profile] = {
    val sizes = config
      .getConfigList("workload.fileProfiles")
      .asScala
      .toVector
      .map(p => Profile(p.getInt("rows"), p.getInt("weight")))
    require(sizes.nonEmpty && sizes.size <= 5, "Configure between one and five file sizes")
    require(sizes.forall(p => p.rows > 0 && p.weight > 0), "File rows and weights must be positive")
    sizes
  }

  def fixtureFiles(config: Config = applicationConfig): Vector[File] =
    profiles(config).map(_.rows).distinct.flatMap(rows => Vector(File(rows, Csv), File(rows, Xlsx)))

  def smokeClientCount(config: Config = applicationConfig): Int = fixtureFiles(config).size + 1

  def submissions(
    role: Role,
    clientCount: Int,
    config: Config = applicationConfig,
    smoke: Boolean = false
  ): Vector[Submission] = {
    require(clientCount > 0, "There must be at least one client")
    val firstReference = role.firstReference
    val nilReturns     = 1
    require(nilReturns >= 0 && nilReturns < clientCount, "Nil returns must leave at least one upload per role")
    val uploadCount    = clientCount - nilReturns
    val sizes          = profiles(config)
    val totalWeight    = sizes.map(_.weight.toLong).sum
    val numerators     = sizes.map(p => uploadCount.toLong * p.weight)
    val counts         = numerators.map(n => (n / totalWeight).toInt)

    val extra   = numerators.indices
      .sortBy(i => (-(numerators(i) % totalWeight), i))
      .take(uploadCount - counts.sum)
      .toSet
    val rows    = sizes.indices.toVector.flatMap { i =>
      Vector.fill(counts(i) + (if (extra(i)) 1 else 0))(sizes(i).rows)
    }
    val uploads = if (smoke) {
      require(clientCount == smokeClientCount(config), "Smoke must include every size and format, plus a nil return")
      fixtureFiles(config).map(Some(_))
    } else
      rows.zipWithIndex.map { case (rowCount, index) =>
        val csv = (index % 2 == 0) == (role == IsaManager)
        Some(File(rowCount, if (csv) Csv else Xlsx))
      }
    val returns = uploads ++ Vector.fill(nilReturns)(None)
    require(
      firstReference >= 100000 && clientCount <= 100000,
      "Z-references must have six digits"
    )
    // Mix sizes through the run with reproducible, independent ordering for each role.
    new Random(2921L + role.firstReference).shuffle(returns).zipWithIndex.map { case (file, index) =>
      Submission(f"Z${firstReference + index}%06d", file)
    }
  }
}
