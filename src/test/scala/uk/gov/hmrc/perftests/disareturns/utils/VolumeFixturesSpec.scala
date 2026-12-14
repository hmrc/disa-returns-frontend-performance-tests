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
import VolumeWorkload._

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.util.zip.ZipFile
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import scala.jdk.CollectionConverters._
import scala.util.Using

class VolumeFixturesSpec extends AnyWordSpec with Matchers {
  "Generated fixtures" should {
    "contain the requested CSV rows with unique, schema-compatible account numbers and NINOs" in {
      val directory = Files.createTempDirectory("disa-volume-csv")
      try {
        val path = VolumeFixtures.generate(directory, File(17, Csv))
        val rows = Files.readAllLines(path, UTF_8).asScala.toVector.map(_.split(",", -1).toVector)
        rows                                                should have size 18
        rows.head                                           should have size 19
        rows.tail.foreach(_ should have size 19)
        rows.tail.map(_.head).distinct                      should have size 17
        rows.tail.map(_(1)).distinct                        should have size 17
        rows.tail.foreach { row =>
          row.head.length should be <= 20
          row(1)          should fullyMatch regex "AB[0-9]{6}A"
          row(11)       shouldBe "2026-09-12"
        }
        Files.writeString(path, "stale fixture")
        VolumeFixtures.generate(directory, File(17, Csv)) shouldBe path
        Files.readAllLines(path).size                     shouldBe 18
      } finally remove(directory)
    }

    "produce an Excel-readable XLSX with shared strings, headers and exactly the requested rows" in {
      val directory = Files.createTempDirectory("disa-volume-xlsx")
      try {
        val path = VolumeFixtures.generate(directory, File(17, Xlsx))
        path.getFileName.toString shouldBe "monthly-return-17.xlsx"
        Using.resource(new ZipFile(path.toFile)) { zip =>
          zip.getEntry("xl/sharedStrings.xml") should not be null
        }
        Using.resource(Files.newInputStream(path)) { input =>
          Using.resource(new XSSFWorkbook(input)) { workbook =>
            val sheet = workbook.getSheetAt(0)
            sheet.getPhysicalNumberOfRows                  shouldBe 19
            sheet.getRow(0).getCell(0).getStringCellValue  shouldBe "Rules"
            sheet.getRow(1).getCell(0).getStringCellValue  shouldBe "Account Number"
            sheet.getRow(2).getCell(0).getStringCellValue  shouldBe "ACC-XLSX-0000001"
            sheet.getRow(18).getCell(1).getStringCellValue shouldBe "AB000017A"
          }
        }
      } finally remove(directory)
    }
  }

  private def remove(directory: java.nio.file.Path): Unit =
    Using.resource(Files.walk(directory)) { paths =>
      paths.iterator().asScala.toVector.reverse.foreach(Files.deleteIfExists(_))
    }
}
