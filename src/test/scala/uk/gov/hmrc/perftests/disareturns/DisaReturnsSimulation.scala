/*
 * Copyright 2023 HM Revenue & Customs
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

package uk.gov.hmrc.perftests.disareturns

import io.gatling.core.Predef._
import io.gatling.core.structure.ChainBuilder
import io.gatling.http.Predef._
import uk.gov.hmrc.performance.simulation.PerformanceTestRunner
import uk.gov.hmrc.perftests.disareturns.MonthlyReturnsRequests._
import uk.gov.hmrc.perftests.disareturns.constants.AppConfig._
import uk.gov.hmrc.perftests.disareturns.testSetup.BaseRequests
import uk.gov.hmrc.perftests.disareturns.utils.{LoadSizing, VolumeFixtures, VolumeWorkload}
import uk.gov.hmrc.perftests.disareturns.utils.VolumeWorkload._

import java.nio.file.Paths
import java.net.URI
import scala.concurrent.{Await, Future}
import scala.concurrent.duration._
import scala.util.control.NonFatal

class DisaReturnsSimulation extends PerformanceTestRunner with BaseRequests {
  private val selected         = definitions(labels)
  private val workloadByRole   = selected.map { definition =>
    val selectedRole = role(definition.id)
    val count        =
      if (runSingleUserJourney) VolumeWorkload.smokeClientCount(applicationConfig)
      else
        LoadSizing.userCount(
          definition.load,
          loadFactor,
          rampUpTime,
          constantRateTime,
          rampDownTime
        )
    selectedRole -> VolumeWorkload.submissions(selectedRole, count, applicationConfig, smoke = runSingleUserJourney)
  }.toMap
  private val workload         = selected.flatMap(d => workloadByRole(role(d.id)).map(role(d.id) -> _))
  private val references       = workload.map(_._2.zReference)
  require(references.distinct.size == references.size, "Client Z-references must be unique across all journeys")
  private val fixtureDirectory = Paths.get("target", "volume-fixtures")
  private val setupTimeout     = 5.minutes
  private val authSessions     = new AuthRequests(
    wsClient,
    authStubHost,
    disaAccountHost,
    s"$disaBaseUrl$disaRoute/monthly-report-submission"
  )
  private var prepared         = Map.empty[String, PreparedSession]

  before {
    try {
      workload.flatMap(_._2.file).distinct.foreach { file =>
        println(s"Preparing ${file.rows}-row ${file.format.extension} fixture")
        VolumeFixtures.generate(fixtureDirectory, file)
      }
      val provision = for {
        _        <- setupSubmissionZReferences(references)
        sessions <-
          workload.grouped(8).foldLeft(Future.successful(Map.empty[String, PreparedSession])) { (previous, batch) =>
            previous.flatMap { accumulated =>
              Future
                .traverse(batch) { case (selectedRole, submission) =>
                  authSessions.prepare(selectedRole, submission.zReference).map(submission.zReference -> _)
                }
                .map(results => accumulated ++ results)
            }
          }
      } yield sessions
      prepared = Await.result(provision, setupTimeout)
      val rows      = workload.flatMap(_._2.file).map(_.rows.toLong).sum
      println(
        s"Prepared mixed workload: ${workload.size} client journeys, $rows upload rows; login and client selection excluded from measurements"
      )
    } catch {
      case NonFatal(error) =>
        try Await.result(testDataCleanUp(references), setupTimeout)
        catch { case NonFatal(cleanupError) => error.addSuppressed(cleanupError) }
        throw error
    }
  }

  after {
    Await.result(testDataCleanUp(references), setupTimeout)
  }

  private def profile(selectedRole: Role, submission: Submission): String =
    submission.file.fold(s"${selectedRole.name} nil return")(file =>
      s"${selectedRole.name} ${file.format.extension} ${file.rows} rows"
    )

  private def sessionSetup(selectedRole: Role): ChainBuilder = {
    val feeder = workloadByRole.getOrElse(selectedRole, Vector.empty).iterator.map { submission =>
      val session = prepared(submission.zReference)
      val file    = submission.file
      Map[String, Any](
        "zReference"    -> submission.zReference,
        "sessionId"     -> session.sessionId,
        "sessionCookie" -> session.cookie,
        "isNilReturn"   -> file.isEmpty,
        "rowCount"      -> file.fold(0)(_.rows),
        "format"        -> file.fold("nil")(_.format.extension),
        "contentType"   -> file.fold("")(_.format.contentType),
        "filePath"      -> file.fold("")(f => VolumeFixtures.path(fixtureDirectory, f).toAbsolutePath.toString),
        "fileName"      -> file.fold("")(f => VolumeFixtures.path(fixtureDirectory, f).getFileName.toString),
        "journeyGroup"  -> profile(selectedRole, submission)
      )
    }
    feed(feeder).exec(
      addCookie(Cookie("mdtp", "#{sessionCookie}").withDomain(new URI(disaBaseUrl).getHost).withPath("/"))
    )
  }

  private val upload: ChainBuilder =
    exec(postYesMonthlyReportSubmissionPage, getUploadPage, postVolumeFileUpload, navigateToFileProcessingPage)
      .exec(pollFileProcessingProgress)
      .exec(continueFromFileProcessing, navigateToUploadedReportFilesPage, postNoUploadedReportFilesPage)

  private val submitReturn = group("#{journeyGroup}") {
    exec(navigateToMonthlyReportSubmissionPage)
      .doIfOrElse(session => session("isNilReturn").as[Boolean]) {
        exec(postNoMonthlyReportSubmissionPage)
      } {
        upload
      }
      .exec(
        navigateToCheckYourAnswersPage,
        postCheckYourAnswersPage,
        navigateToDeclarationPage,
        postDeclarationPage,
        navigateToSubmissionCompletePage
      )
  }

  setup("prepare-im", "Prepare IM session").withActions(sessionSetup(IsaManager).actionBuilders.reverse: _*)
  setup("prepare-agent", "Prepare agent session").withActions(sessionSetup(Agent).actionBuilders.reverse: _*)
  setup("submit-returns", "Submit return").withActions(submitReturn.actionBuilders.reverse: _*)

  private val completionAssertions =
    workload.groupBy { case (selectedRole, submission) => profile(selectedRole, submission) }.toVector.map {
      case (groupName, submissions) =>
        details("Submit return" / groupName / "Navigate to Submission Complete Page").successfulRequests.count
          .is(submissions.size.toLong)
    }

  override def runSimulation(): Unit = {
    val configuredJourneys = journeys
    println(s"Combined peak arrival rate: ${configuredJourneys.map(_.load).sum * loadFactor} journeys/sec")
    val populations        = if (runSingleUserJourney) {
      configuredJourneys.zip(selected).map { case (journey, definition) =>
        journey.builder.inject(atOnceUsers(workloadByRole(role(definition.id)).size))
      }
    } else withInjectedLoad(configuredJourneys)
    val simulation         = setUp(populations: _*)
      .protocols(httpProtocol.header("X-Session-ID", "#{sessionId}"))
      .assertions(completionAssertions: _*)
    if (runSingleUserJourney) simulation.assertions(global.failedRequests.count.is(0))
    else
      simulation
        .assertions(global.failedRequests.percent.lte(percentageFailureThreshold))
        .assertions(forAll.failedRequests.percent.lte(requestPercentageFailureThreshold))
  }

  runSimulation()
}
