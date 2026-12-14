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
import com.typesafe.config.ConfigFactory
import uk.gov.hmrc.performance.conf.{JourneyConfiguration, PerftestConfiguration}
import VolumeWorkload._

class VolumeWorkloadSpec extends AnyWordSpec with Matchers {
  private val runner                                       = new JourneyConfiguration with PerftestConfiguration {}
  private def count(load: Double, factor: Double = 1): Int = LoadSizing.userCount(
    load,
    factor,
    runner.rampUpTime,
    runner.constantRateTime,
    runner.rampDownTime
  )

  "The configured workload" should {
    "use the agreed 240-client baseline with standard minute durations at one combined journey per second" in {
      runner.rampUpTime.toMinutes       shouldBe 1
      runner.constantRateTime.toMinutes shouldBe 3
      runner.rampDownTime.toMinutes     shouldBe 1
      val definitions = runner.definitions()
      definitions.map(_.id).toSet shouldBe Set("isa-manager", "agent")
      definitions.map(_.load).sum shouldBe (1.0 +- 0.000000001)
      definitions.foreach(_.load shouldBe (0.5 +- 0.000000001))
      definitions.foreach(_.parts.last shouldBe "submit-returns")
    }

    "prepare exactly the clients injected by the runner, with balanced roles and formats" in {
      val all = runner.definitions().flatMap { definition =>
        val selectedRole = role(definition.id)
        val users        = count(definition.load)
        users shouldBe 120
        val clients = submissions(selectedRole, users)
        clients                                          should have size users
        clients.count(_.file.isEmpty)                  shouldBe 1
        clients.flatMap(_.file).map(_.rows.toLong).sum shouldBe 1500000L
        clients
      }
      all should have size 240
      all.map(_.zReference).distinct             should have size 240
      all.map(_.zReference).foreach(_ should fullyMatch regex "Z[89][0-9]{5}")
      val files = all.flatMap(_.file)
      files                                      should have size 238
      files
        .groupMapReduce(_.rows)(_ => 1)(_ + _) shouldBe Map(
        2000   -> 180,
        10000  -> 44,
        40000  -> 10,
        200000 -> 2,
        700000 -> 2
      )
      files.map(_.rows.toLong).sum             shouldBe 3000000L
      Vector(Csv, Xlsx).foreach { format =>
        files.filter(_.format == format)                          should have size 119
        files.filter(_.format == format).map(_.rows.toLong).sum shouldBe 1500000L
      }
    }

    "scale the client population with the runner's load and duration settings" in {
      val load = runner.definitions().head.load
      count(load, 2) shouldBe 240
      val shorter = LoadSizing.userCount(load, 1, runner.rampUpTime, runner.rampUpTime, runner.rampDownTime)
      shorter                               shouldBe 60
      submissions(IsaManager, count(load, 2)) should have size 240
    }

    "read the requested sizes and weights directly from configuration" in {
      val config  = ConfigFactory
        .parseString("""
        workload.fileProfiles = [{ rows = 17, weight = 1 }, { rows = 29, weight = 1 }]
      """)
        .withFallback(VolumeWorkload.applicationConfig)
        .resolve()
      val clients = submissions(IsaManager, 5, config)
      clients.flatMap(_.file).groupMapReduce(_.rows)(_ => 1)(_ + _) shouldBe Map(17 -> 2, 29 -> 2)
    }

    "reject invalid profile rows and weights and overflowing reference populations" in {
      Seq("workload.fileProfiles=[{rows=0,weight=1}]", "workload.fileProfiles=[{rows=17,weight=0}]").foreach {
        setting =>
          val config = ConfigFactory.parseString(setting).withFallback(VolumeWorkload.applicationConfig).resolve()
          an[IllegalArgumentException] should be thrownBy submissions(Agent, 3, config)
      }
      an[IllegalArgumentException] should be thrownBy submissions(Agent, 100001)
    }

    "give smoke one CSV and one XLSX of every size plus nil, for each role" in {
      smokeClientCount() shouldBe 11
      Vector(IsaManager, Agent).foreach { selectedRole =>
        val clients = submissions(selectedRole, smokeClientCount(), smoke = true)
        clients                         should have size 11
        clients                       shouldBe submissions(selectedRole, smokeClientCount(), smoke = true)
        clients.flatMap(_.file).toSet shouldBe fixtureFiles().toSet
        clients.flatMap(_.file)         should have size 10
        clients.count(_.file.isEmpty) shouldBe 1
      }
    }
  }
}
