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

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}
import org.apache.poi.xssf.streaming.SXSSFWorkbook
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import scala.io.Source
import scala.util.Using
import VolumeWorkload._

object VolumeFixtures {
  def main(args: Array[String]): Unit = {
    val directory = Paths.get(args.headOption.getOrElse("target/volume-fixtures"))
    VolumeWorkload.fixtureFiles().foreach { file =>
      val output = generate(directory, file)
      println(s"${file.rows} ${file.format.extension} rows: $output (${Files.size(output)} bytes)")
    }
  }

  private lazy val template = Using.resource(Source.fromResource("data/isa-monthly-return-3000.csv")) { source =>
    val lines = source.getLines()
    (lines.next().split(",", -1).toVector, lines.next().split(",", -1).toVector)
  }

  def path(directory: Path, file: File): Path =
    directory.resolve(s"monthly-return-${file.rows}.${file.format.extension}")

  def generate(directory: Path, file: File): Path = {
    Files.createDirectories(directory)
    val output = path(directory, file)
    file.format match {
      case Csv  => writeCsv(output, file)
      case Xlsx => writeXlsx(output, file)
    }
    output.toAbsolutePath
  }

  private def values(index: Int, format: Format): Vector[String] =
    template._2.updated(0, f"ACC-${format.extension.toUpperCase}-$index%07d").updated(1, f"AB$index%06d" + "A")

  private def writeCsv(output: Path, file: File): Unit =
    Using.resource(Files.newBufferedWriter(output, UTF_8)) { writer =>
      writer.write(template._1.mkString(",") + "\r\n")
      (1 to file.rows).foreach(index => writer.write(values(index, Csv).mkString(",") + "\r\n"))
    }

  private def writeXlsx(output: Path, file: File): Unit =
    Using.resource(new SXSSFWorkbook(new XSSFWorkbook(), 100, true, true)) { workbook =>
      val sheet                                        = workbook.createSheet("Monthly return")
      def row(index: Int, cells: Vector[String]): Unit = {
        val excelRow = sheet.createRow(index)
        cells.zipWithIndex.foreach { case (value, column) =>
          excelRow.createCell(column).setCellValue(value)
        }
      }
      row(0, Vector("Rules"))
      row(1, template._1)
      (1 to file.rows).foreach(index => row(index + 1, values(index, Xlsx)))
      Using.resource(Files.newOutputStream(output))(workbook.write)
    }
}
