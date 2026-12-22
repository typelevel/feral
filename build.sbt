/*
 * Copyright 2021 Typelevel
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

import com.typesafe.tools.mima.core._

name := "feral"

ThisBuild / tlBaseVersion := "0.3"
ThisBuild / startYear := Some(2021)

ThisBuild / developers := List(
  tlGitHubDev("armanbilge", "Arman Bilge"),
  tlGitHubDev("bpholt", "Brian Holt"),
  tlGitHubDev("djspiewak", "Daniel Spiewak")
)

ThisBuild / githubWorkflowJavaVersions := Seq("11", "17").map(JavaSpec.corretto(_))

ThisBuild / githubWorkflowBuildMatrixExclusions ++=
  List("rootJS", "rootJVM").map(p => MatrixExclude(Map("project" -> p, "scala" -> "2.12"))) ++
    List("2.13", "3").map(s => MatrixExclude(Map("project" -> "rootSbtScalafix", "scala" -> s)))

ThisBuild / githubWorkflowBuildMatrixAdditions ~= { matrix =>
  matrix + ("project" -> (matrix("project") :+ "rootSbtScalafix"))
}

ThisBuild / githubWorkflowBuildPreamble +=
  WorkflowStep.Use(
    UseRef.Public("actions", "setup-node", "v7"),
    name = Some("Setup NodeJS v24 LTS"),
    params = Map("node-version" -> "24"),
    cond = Some("matrix.project == 'rootJS'")
  )

ThisBuild / mergifyStewardConfig ~= {
  _.map {
    _.withMergeMinors(true).withAuthor("typelevel-steward[bot]")
  }
}

val Scala212 = "2.12.21"
val Scala213 = "2.13.18"
val Scala3 = "3.3.9"
ThisBuild / crossScalaVersions := Seq(Scala212, Scala3, Scala213)

val catsEffectVersion = "3.7.1"
val circeVersion = "0.14.17"
val fs2Version = "3.16.0"
val http4sVersion = "0.23.39"
val natchezVersion = "0.3.10"
val munitVersion = "1.3.1"
val munitCEVersion = "2.2.1"
val scalacheckEffectVersion = "2.1.0"
val scalaJavaTimeVersion = "2.7.0"

lazy val commonSettings = Seq(
  crossScalaVersions := Seq(Scala3, Scala213)
)

lazy val root =
  tlCrossRootProject
    .aggregate(
      lambda,
      lambdaHttp4s,
      lambdaCloudFormationCustomResource,
      googleCloudHttp4s,
      googleCloud,
      azureFunctions,
      examples,
      unidocs
    )
    .configureRoot(
      _.aggregate(sbtLambda).aggregate(scalafix.componentProjectReferences: _*)
    )

lazy val rootSbtScalafix = project
  .in(file(".rootSbtScalafix"))
  .aggregate(sbtLambda)
  .aggregate(scalafix.componentProjectReferences: _*)
  .enablePlugins(NoPublishPlugin)

lazy val lambda = crossProject(JSPlatform, JVMPlatform)
  .in(file("lambda"))
  .settings(
    name := "feral-lambda",
    libraryDependencies ++= Seq(
      "org.typelevel" %%% "cats-effect" % catsEffectVersion,
      "org.tpolecat" %%% "natchez-core" % natchezVersion,
      "io.circe" %%% "circe-scodec" % circeVersion,
      "io.circe" %%% "circe-jawn" % circeVersion,
      "com.comcast" %%% "ip4s-core" % "3.8.0",
      "org.scodec" %%% "scodec-bits" % "1.2.5",
      "org.scalameta" %%% "munit-scalacheck" % munitVersion % Test,
      "org.typelevel" %%% "munit-cats-effect" % munitCEVersion % Test,
      "io.circe" %%% "circe-literal" % circeVersion % Test
    ),
    mimaBinaryIssueFilters ++= Seq(
      ProblemFilters.exclude[IncompatibleResultTypeProblem]("feral.lambda.IOLambda.setupMemo")
    )
  )
  .settings(commonSettings)
  .jsSettings(
    libraryDependencies ++= Seq(
      "io.circe" %%% "circe-scalajs" % circeVersion,
      "io.github.cquiroz" %%% "scala-java-time" % scalaJavaTimeVersion
    ),
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.CommonJSModule) }
  )
  .jvmSettings(
    Test / fork := true,
    libraryDependencies ++= Seq(
      "com.amazonaws" % "aws-lambda-java-core" % "1.4.1",
      "co.fs2" %%% "fs2-io" % fs2Version
    )
  )

lazy val sbtLambda = project
  .in(file("sbt-lambda"))
  .enablePlugins(SbtPlugin, BuildInfoPlugin)
  .settings(
    name := "sbt-feral-lambda",
    crossScalaVersions := Seq(Scala212),
    addSbtPlugin("org.scala-js" % "sbt-scalajs" % scalaJSVersion),
    addSbtPlugin("io.chrisdavenport" %% "sbt-npm-package" % "0.2.1"),
    buildInfoPackage := "feral.lambda.sbt",
    buildInfoKeys += organization,
    scriptedLaunchOpts := {
      scriptedLaunchOpts.value ++ Seq("-Xmx1024M", "-Dplugin.version=" + version.value)
    },
    scripted := scripted.dependsOn(lambda.js / publishLocal).evaluated,
    Test / test := scripted.toTask("").value
  )

lazy val lambdaHttp4s = crossProject(JSPlatform, JVMPlatform)
  .crossType(CrossType.Pure)
  .in(file("lambda-http4s"))
  .settings(
    name := "feral-lambda-http4s",
    libraryDependencies ++= Seq(
      "org.http4s" %%% "http4s-server" % http4sVersion
    )
  )
  .settings(commonSettings)
  .dependsOn(lambda % "compile->compile;test->test")
  .jsSettings(
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.CommonJSModule) }
  )

lazy val lambdaCloudFormationCustomResource = crossProject(JSPlatform, JVMPlatform)
  .crossType(CrossType.Pure)
  .in(file("lambda-cloudformation-custom-resource"))
  .settings(
    name := "feral-lambda-cloudformation-custom-resource",
    scalacOptions ++= (CrossVersion.partialVersion(scalaVersion.value) match {
      case Some((2, 13)) => Seq("-Ywarn-macros:after")
      case _ => Nil
    }),
    libraryDependencies ++= Seq(
      "io.monix" %%% "newtypes-core" % "1.0.0",
      "org.http4s" %%% "http4s-client" % http4sVersion,
      "org.http4s" %%% "http4s-circe" % http4sVersion,
      "org.http4s" %%% "http4s-dsl" % http4sVersion % Test,
      "org.scalameta" %%% "munit-scalacheck" % munitVersion % Test,
      "org.typelevel" %%% "munit-cats-effect" % munitCEVersion % Test,
      "org.typelevel" %%% "scalacheck-effect" % scalacheckEffectVersion % Test,
      "org.typelevel" %%% "scalacheck-effect-munit" % scalacheckEffectVersion % Test,
      "com.eed3si9n.expecty" %%% "expecty" % "0.17.1" % Test,
      "io.circe" %%% "circe-testing" % circeVersion % Test
    )
  )
  .settings(commonSettings)
  .dependsOn(lambda)

lazy val examples = crossProject(JSPlatform, JVMPlatform)
  .in(file("examples"))
  .settings(
    libraryDependencies ++= Seq(
      "org.http4s" %%% "http4s-dsl" % http4sVersion,
      "org.http4s" %%% "http4s-ember-client" % http4sVersion,
      "org.tpolecat" %%% "natchez-xray" % natchezVersion,
      "org.tpolecat" %%% "natchez-http4s" % "0.6.2",
      "org.tpolecat" %%% "skunk-core" % "0.6.5"
    )
  )
  .settings(commonSettings)
  .dependsOn(lambda, lambdaHttp4s, googleCloudHttp4s)
  .jsSettings(
    scalaJSUseMainModuleInitializer := true,
    Compile / mainClass := Some("feral.examples.http4sGoogleCloudHandler"),
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.CommonJSModule) }
  )
  .jvmSettings(
    libraryDependencies ++= Seq(
      "com.google.cloud.functions.invoker" % "java-function-invoker" % "1.4.3"
    )
  )
  .enablePlugins(NoPublishPlugin)

lazy val unidocs = project
  .in(file("unidocs"))
  .enablePlugins(TypelevelUnidocPlugin)
  .settings(
    name := "feral-docs",
    ScalaUnidoc / unidoc / unidocProjectFilter := {
      if (scalaBinaryVersion.value == "2.12")
        inProjects(sbtLambda)
      else
        inProjects(
          lambda.jvm,
          lambdaHttp4s.jvm,
          lambdaCloudFormationCustomResource.jvm
        )
    }
  )

lazy val scalafix = tlScalafixProject
  .rulesSettings(
    name := "feral-scalafix",
    startYear := Some(2023),
    crossScalaVersions := Seq(Scala212)
  )
  .inputSettings(
    crossScalaVersions := Seq(Scala213),
    libraryDependencies += "org.typelevel" %%% "feral-lambda-http4s" % "0.2.4",
    headerSources / excludeFilter := AllPassFilter
  )
  .inputConfigure(_.disablePlugins(ScalafixPlugin))
  .outputSettings(
    crossScalaVersions := Seq(Scala213),
    headerSources / excludeFilter := AllPassFilter
  )
  .outputConfigure(_.dependsOn(lambdaHttp4s.jvm).disablePlugins(ScalafixPlugin))
  .testsSettings(
    startYear := Some(2023),
    crossScalaVersions := Seq(Scala212)
  )

lazy val googleCloudHttp4s = crossProject(JSPlatform, JVMPlatform)
  .in(file("google-cloud-http4s"))
  .settings(
    name := "feral-google-cloud-http4s",
    libraryDependencies ++= Seq(
      "org.typelevel" %%% "cats-effect" % catsEffectVersion,
      "org.scodec" %%% "scodec-bits" % "1.2.0",
      "org.http4s" %%% "http4s-server" % http4sVersion,
      "org.scalameta" %%% "munit-scalacheck" % munitVersion % Test,
      "org.typelevel" %%% "munit-cats-effect" % munitCEVersion % Test
    ),
    tlVersionIntroduced := List("2.13", "3").map(_ -> "0.3.1").toMap
  )
  .settings(commonSettings)
  .jsSettings(
    libraryDependencies ++= Seq(
      "io.github.cquiroz" %%% "scala-java-time" % scalaJavaTimeVersion
    )
  )
  .jvmSettings(
    Test / fork := true,
    libraryDependencies ++= Seq(
      "com.google.cloud.functions" % "functions-framework-api" % "1.1.4" % Provided,
      "co.fs2" %%% "fs2-io" % fs2Version
    )
  )

lazy val googleCloud = crossProject(JSPlatform, JVMPlatform)
  .in(file("google-cloud"))
  .settings(
    name := "feral-google-cloud",
    libraryDependencies ++= Seq(
      "org.typelevel" %%% "cats-effect" % catsEffectVersion,
      "org.scodec" %%% "scodec-bits" % "1.2.0",
      "io.circe" %%% "circe-core" % circeVersion,
      "io.circe" %%% "circe-generic" % circeVersion,
      "org.scalameta" %%% "munit-scalacheck" % munitVersion % Test,
      "org.typelevel" %%% "munit-cats-effect" % munitCEVersion % Test,
      "io.circe" %%% "circe-literal" % circeVersion % Test
    ),
    tlVersionIntroduced := List("2.13", "3").map(_ -> "0.3.2").toMap
  )
  .settings(commonSettings)
  .jsSettings(
    libraryDependencies ++= Seq(
      "io.github.cquiroz" %%% "scala-java-time" % scalaJavaTimeVersion
    )
  )
  .jvmSettings(
    Test / fork := true,
    libraryDependencies ++= Seq(
      "com.google.cloud.functions" % "functions-framework-api" % "1.1.4" % Provided,
      "co.fs2" %%% "fs2-io" % fs2Version
    )
  )

lazy val azureFunctions = crossProject(JSPlatform, JVMPlatform)
  .in(file("azure-functions"))
  .settings(
    name := "feral-azure-functions",
    libraryDependencies ++= Seq(
      "org.typelevel" %%% "cats-effect" % catsEffectVersion,
      "io.circe" %%% "circe-scodec" % circeVersion,
      "org.http4s" %%% "http4s-server" % http4sVersion,
      "co.fs2" %%% "fs2-io" % fs2Version
    ),
    tlVersionIntroduced := List("2.13", "3").map(_ -> "0.3.2").toMap
  )
  .settings(commonSettings)
  .jsSettings(
    libraryDependencies ++= Seq(
    ),
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.CommonJSModule) }
  )
  .jvmSettings(
    Test / fork := true,
    libraryDependencies ++= Seq()
  )
