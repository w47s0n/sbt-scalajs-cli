package com.w47s0n.scalajscli.util

import java.nio.file.{Files, Paths}
import java.nio.file.Path

import scala.sys.process._
import scala.tools.util.PathResolver.AsLines
import scala.util.matching.Regex

import LoggingUtils._
import com.w47s0n.consolebox.*
import com.w47s0n.consolebox.Consolebox
import com.w47s0n.scalajscli.util.ScalaJSCodeWatcher.CompanionProcess
import sbt.File

object CLIHelper {
  private val DevServerUrl = "http://localhost:9876"

  case class FastOptJS(sourceDirs: List[Path], compilationRunner: () => Boolean)

  /* npm, bun, yan.... */
  case class JSDevServer(
    runCommand: Cmd,
    installPackagesCommand: Cmd,
    startupMessage: String,
    successMessage: String,
  )

  case class Cmd(command: String, successPattern: Regex, workingDir: Option[File] = None)

  def boxedConfigs(configs: (String, String)*): String = {
    val formattedLines = configs.map { case (key, value) => s"$key: $value" }
    Consolebox.box(formattedLines.mkString("\n"))
  }

  private def installPackages(cmd: Cmd): Unit = {
    val successMessage = boxedSuccess("Installed packages successfully !")
    runOrFail(cmd, successMessage)
  }

  private def runOrFail(cmd: Cmd, successMessage: String): Unit = {
    val exitCode = CommandWatcher.watch(cmd, successMessage)
    if (exitCode != 0) {
      sys.error(s"'${cmd.command}' failed with exit code $exitCode")
    }
  }

  private def removeDistFolderIfAny(prefix: String = ""): Unit = {
    val distFolder = Paths.get(s"${prefix}dist")
    if (Files.exists(distFolder)) {
      s"rm -r ${prefix}dist".!
      logWarning(s"Deleted existing '${prefix}dist' folder")
    }
  }

  case class JSBundle(
    buildCommand: Cmd,
    installPackagesCommand: Cmd,
    startupMessage: String,
    successMessage: String,
  )

  def bundleJs(bundle: JSBundle): Unit = {
    installPackages(bundle.installPackagesCommand)
    println(Consolebox.box(bundle.startupMessage))
    runOrFail(
      bundle.buildCommand,
      boxedSuccess(bundle.successMessage),
    )
  }

  def startDevEnvironment(fastOptJSTask: FastOptJS, js: JSDevServer, logFile: File): Unit = {
    openLogFile(logFile)
    logScalaJsInfo(s"Logging to ${logFile.getPath}")
    installPackages(js.installPackagesCommand)
    val toolName = js.runCommand.command.split(" ").head
    out(Consolebox.box(js.startupMessage))
    val viteServerStarter = () => {
      var viteReadyCalled = false
      val viteLogger      = ProcessLogger(
        line => {
          if (js.runCommand.successPattern.findFirstIn(line).isDefined && !viteReadyCalled) {
            viteReadyCalled = true
            logSuccess(js.successMessage)
          }
          out(s"[$toolName] $line")
        },
        line => {
          // Filter stderr: only treat actual errors as errors
          val lowerLine     = line.toLowerCase
          val isActualError = lowerLine.contains("error:") ||
            lowerLine.contains("panic") ||
            lowerLine.contains("fatal") ||
            lowerLine.contains("failed to") ||
            (lowerLine.contains("error") && lowerLine.contains("code"))

          if (isActualError) {
            logError(s"[$toolName] $line")
          } else {
            out(s"[$toolName] $line")
          }
        },
      )

      Process(
        js.runCommand.command.split(" "),
        js.runCommand.workingDir,
        "FORCE_COLOR" -> "1",
      ).run(viteLogger)
    }

    new ScalaJSCodeWatcher(fastOptJSTask, CompanionProcess(toolName, viteServerStarter)).start()
  }
}
