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

import com.sun.net.httpserver.{HttpExchange, HttpHandler, HttpServer}
import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.stream.Materializer
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec
import play.api.libs.json.Json
import play.api.libs.ws.ahc.StandaloneAhcWSClient
import uk.gov.hmrc.perftests.disareturns.models.SetupFailure
import uk.gov.hmrc.perftests.disareturns.utils.VolumeWorkload._

import java.net.{InetSocketAddress, URLDecoder}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.ConcurrentLinkedQueue
import scala.concurrent.{Await, ExecutionContext}
import scala.concurrent.duration._
import scala.io.Source
import scala.jdk.CollectionConverters._
import scala.util.Using

class AuthRequestsSpec extends AnyWordSpec with Matchers {
  case class Request(path: String, method: String, body: String, authorization: Option[String], cookie: Option[String])

  private def withServer(
    preferencesStatus: Int = 204
  )(test: (AuthRequests, ConcurrentLinkedQueue[Request]) => Unit): Unit = {
    implicit val system: ActorSystem        = ActorSystem("auth-session-test")
    implicit val materializer: Materializer = Materializer(system)
    implicit val ec: ExecutionContext       = system.dispatcher
    val ws                                  = StandaloneAhcWSClient()
    val requests                            = new ConcurrentLinkedQueue[Request]()
    val server                              = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext(
      "/",
      new HttpHandler {
        override def handle(exchange: HttpExchange): Unit = {
          val body = Using.resource(Source.fromInputStream(exchange.getRequestBody, "UTF-8"))(_.mkString)
          val path = exchange.getRequestURI.getPath
          requests.add(
            Request(
              path,
              exchange.getRequestMethod,
              body,
              Option(exchange.getRequestHeaders.getFirst("Authorization")),
              Option(exchange.getRequestHeaders.getFirst("Cookie"))
            )
          )
          if (path == "/auth-login-stub/gg-sign-in") {
            exchange.getResponseHeaders.add("Set-Cookie", "mdtp=signed-test-session; Path=/; HttpOnly")
            exchange.sendResponseHeaders(303, -1)
          } else if (path == "/auth-login-stub/session") {
            val html  =
              """<td data-session-id="authToken"><code>Bearer test-agent-session</code></td><td data-session-id="sessionId"><code>session-test-browser</code></td>"""
            val bytes = html.getBytes(UTF_8)
            exchange.getResponseHeaders.add("Content-Type", "text/html")
            exchange.sendResponseHeaders(200, bytes.length)
            exchange.getResponseBody.write(bytes)
          } else exchange.sendResponseHeaders(preferencesStatus, -1)
          exchange.close()
        }
      }
    )
    server.start()
    try {
      val url = s"http://127.0.0.1:${server.getAddress.getPort}"
      test(new AuthRequests(ws, url, url, s"$url/continue"), requests)
    } finally {
      server.stop(0)
      ws.close()
      Await.result(system.terminate(), 10.seconds)
    }
  }

  private def form(body: String): Map[String, String] = body
    .split("&")
    .map { pair =>
      val parts = pair.split("=", 2)
      URLDecoder.decode(parts(0), "UTF-8") -> URLDecoder.decode(parts(1), "UTF-8")
    }
    .toMap

  "Agent provisioning" should {
    "obtain a signed browser session and select its delegated client with that session's bearer token" in {
      withServer() { (setup, recorded) =>
        val session = Await.result(setup.prepare(Agent, "Z900000"), 10.seconds)
        session shouldBe PreparedSession("Bearer test-agent-session", "session-test-browser", "signed-test-session")
        val requests = recorded.asScala.toVector
        requests.map(_.path) shouldBe Vector(
          "/auth-login-stub/gg-sign-in",
          "/auth-login-stub/session",
          "/disa-account/agents/preferences"
        )
        val login = form(requests.head.body)
        login("affinityGroup")                                shouldBe "Agent"
        login("groupIdentifier")                                should not be empty
        login("mdtp.sessionId")                                 should startWith("session-")
        login("enrolment[0].name")                            shouldBe "HMRC-AS-AGENT"
        login("enrolment[0].state")                           shouldBe "Activated"
        login("delegatedEnrolment[0].delegatedAuthRule")      shouldBe "disa-auth"
        login("delegatedEnrolment[0].taxIdentifier[0].value") shouldBe "Z900000"
        requests(1).cookie                                    shouldBe Some("mdtp=signed-test-session")
        requests(2).method                                    shouldBe "PUT"
        requests(2).authorization                             shouldBe Some(session.authorization)
        Json.parse(requests(2).body)                          shouldBe Json.obj("zReference" -> "Z900000")
      }
    }

    "fail setup when the client preference cannot be saved" in {
      withServer(403) { (setup, _) =>
        an[SetupFailure] should be thrownBy Await.result(setup.prepare(Agent, "Z900000"), 10.seconds)
      }
    }

    "provision direct ISA managers without calling agent preferences" in {
      withServer() { (setup, recorded) =>
        Await.result(setup.prepare(IsaManager, "Z800000"), 10.seconds)
        val requests = recorded.asScala.toVector
        requests should have size 2
        val login = form(requests.head.body)
        login("affinityGroup")                                shouldBe "Organisation"
        login("enrolment[0].name")                            shouldBe "HMRC-DISA-ORG"
        login("enrolment[0].taxIdentifier[0].value")          shouldBe "Z800000"
        login.keys.exists(_.startsWith("delegatedEnrolment")) shouldBe false
      }
    }

    "reject session utility responses missing the bearer token" in {
      an[IllegalStateException] should be thrownBy AuthRequests.sessionAttribute("<html></html>", "authToken")
    }
  }
}
