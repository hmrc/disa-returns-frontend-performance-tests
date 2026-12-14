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

package uk.gov.hmrc.perftests.disareturns

import play.api.libs.json.Json
import play.api.libs.ws.DefaultBodyWritables._
import play.api.libs.ws.ahc.StandaloneAhcWSClient
import uk.gov.hmrc.perftests.disareturns.models.SetupAssertions
import uk.gov.hmrc.perftests.disareturns.utils.VolumeWorkload._

import java.util.UUID
import scala.concurrent.{ExecutionContext, Future}

case class PreparedSession(authorization: String, sessionId: String, cookie: String)

object AuthRequests {
  def loginForm(role: Role, zReference: String, identity: String, continueUrl: String): Map[String, Seq[String]] = {
    val common    = Map(
      "redirectionUrl"     -> continueUrl,
      "credentialStrength" -> "strong",
      "credentialRole"     -> "User",
      "confidenceLevel"    -> "50",
      "authorityId"        -> identity,
      "groupIdentifier"    -> s"group-$identity",
      "mdtp.deviceId"      -> "disa-perftest",
      "mdtp.sessionId"     -> s"session-$identity",
      "affinityGroup"      -> (if (role == Agent) "Agent" else "Organisation"),
      "enrolment[0].state" -> "Activated"
    )
    val enrolment =
      if (role == Agent)
        Map(
          "enrolment[0].name"                            -> "HMRC-AS-AGENT",
          "enrolment[0].taxIdentifier[0].name"           -> "AgentReferenceNumber",
          "enrolment[0].taxIdentifier[0].value"          -> "TARN0000001",
          "delegatedEnrolment[0].key"                    -> "HMRC-DISA-ORG",
          "delegatedEnrolment[0].taxIdentifier[0].name"  -> "ZREF",
          "delegatedEnrolment[0].taxIdentifier[0].value" -> zReference,
          "delegatedEnrolment[0].delegatedAuthRule"      -> "disa-auth",
          "agent.agentId"                                -> "disa-performance-agent",
          "agent.agentFriendlyName"                      -> "DISA performance agent"
        )
      else
        Map(
          "enrolment[0].name"                            -> "HMRC-DISA-ORG",
          "enrolment[0].taxIdentifier[0].name"           -> "ZREF",
          "enrolment[0].taxIdentifier[0].value"          -> zReference
        )
    (common ++ enrolment).map { case (key, value) => key -> Seq(value) }
  }

  // Client preferences need the bearer token belonging to this browser session.
  // The login redirect provides its cookie, but no bearer header. The stub's session
  // utility exposes that token without requiring the tests to decode the cookie.
  // See disa-returns-api-tests: api/service/AuthService and api/helpers/AuthHelper.
  def sessionAttribute(html: String, name: String): String = {
    val pattern =
      ("(?s)data-session-id=\"" + java.util.regex.Pattern.quote(name) + "\"[^>]*>\\s*<code[^>]*>(.*?)</code>").r
    val value   = pattern
      .findFirstMatchIn(html)
      .map(_.group(1).trim)
      .filter(_.nonEmpty)
      .getOrElse(throw new IllegalStateException(s"Auth session utility returned no $name"))
    value
      .replace("&quot;", "\"")
      .replace("&#x27;", "'")
      .replace("&#39;", "'")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&amp;", "&")
  }
}

class AuthRequests(
  ws: StandaloneAhcWSClient,
  authStubBaseUrl: String,
  accountBaseUrl: String,
  continueUrl: String
)(implicit
  ec: ExecutionContext
) extends SetupAssertions {

  def prepare(role: Role, zReference: String): Future[PreparedSession] = {
    val identity = UUID.randomUUID().toString
    ws.url(s"$authStubBaseUrl/auth-login-stub/gg-sign-in")
      .withFollowRedirects(false)
      .post(AuthRequests.loginForm(role, zReference, identity, continueUrl))
      .flatMap { login =>
        ensureSetup(login.status == 303, s"Failed to prepare ${role.name} browser session: HTTP ${login.status}")
        val cookie = login.cookies
          .find(_.name == "mdtp")
          .map(_.value)
          .getOrElse(throw new IllegalStateException("Auth login stub returned no mdtp session cookie"))
        ws.url(s"$authStubBaseUrl/auth-login-stub/session")
          .addHttpHeaders("Cookie" -> s"mdtp=$cookie")
          .get()
          .flatMap { details =>
            ensureSetup(details.status == 200, s"Failed to read the prepared test session: HTTP ${details.status}")
            val session = PreparedSession(
              AuthRequests.sessionAttribute(details.body, "authToken"),
              AuthRequests.sessionAttribute(details.body, "sessionId"),
              cookie
            )
            if (role == Agent) {
              ws.url(s"$accountBaseUrl/disa-account/agents/preferences")
                .addHttpHeaders("Content-Type" -> "application/json", "Authorization" -> session.authorization)
                .put(Json.stringify(Json.obj("zReference" -> zReference)))
                .map { preference =>
                  ensureSetup(
                    preference.status == 204,
                    s"Failed to select the agent client $zReference: HTTP ${preference.status}"
                  )
                  session
                }
            } else Future.successful(session)
          }
      }
  }
}
