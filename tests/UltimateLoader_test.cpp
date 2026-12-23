// SPDX-License-Identifier: GPL-3.0-only
/*
 *  Ultimate Launcher - Minecraft Launcher
 *  Copyright (C) 2026 Ultimate Launcher Contributors
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, version 3.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

#include <QTemporaryDir>
#include <QDir>
#include <QFile>
#include <QTest>

#include <minecraft/UltimateLoader.h>
#include <minecraft/UltimateLoaderReport.h>

class UltimateLoaderTest : public QObject {
    Q_OBJECT

   private slots:
    void baseIsChosenFromWhatExists_data()
    {
        QTest::addColumn<QString>("game");
        QTest::addColumn<QSet<ModLoaderType>>("available");
        QTest::addColumn<QString>("expected");

        const QSet<ModLoaderType> everything{ ModLoaderType::NeoForge, ModLoaderType::Forge, ModLoaderType::Fabric, ModLoaderType::Quilt };
        QTest::newRow("newest") << "26.4.1" << everything << "neoforge";
        QTest::newRow("1.21.1") << "1.21.1" << everything << "neoforge";
        // NeoForge was still finding its feet on 1.20.1, and mods for that version are made for Forge.
        QTest::newRow("1.20.1") << "1.20.1" << everything << "forge";
        QTest::newRow("1.16.5") << "1.16.5" << QSet<ModLoaderType>{ ModLoaderType::Forge, ModLoaderType::Fabric, ModLoaderType::Quilt } << "forge";
        QTest::newRow("1.12.2") << "1.12.2" << QSet<ModLoaderType>{ ModLoaderType::Forge, ModLoaderType::LiteLoader } << "forge";
        QTest::newRow("no forge family") << "1.20.3" << QSet<ModLoaderType>{ ModLoaderType::Fabric, ModLoaderType::Quilt } << "fabric";
        QTest::newRow("only neoforge") << "1.20.1" << QSet<ModLoaderType>{ ModLoaderType::NeoForge } << "neoforge";
        QTest::newRow("nothing") << "1.0" << QSet<ModLoaderType>{} << "";
    }

    void baseIsChosenFromWhatExists()
    {
        QFETCH(QString, game);
        QFETCH(QSet<ModLoaderType>, available);
        QFETCH(QString, expected);
        const auto base = UltimateLoader::chooseBase(game, available);
        QCOMPARE(base.isValid() ? base.toString() : QString(), expected);
    }

    void modsOfTheseLoadersCanBeUsed()
    {
        // Forge and NeoForge can take in Fabric mods. The other way round there is nothing to put Forge mods on.
        QCOMPARE(UltimateLoader::usableLoaders(ModLoaderType::NeoForge),
                 (QList<ModLoaderType>{ ModLoaderType::NeoForge, ModLoaderType::Forge, ModLoaderType::Fabric, ModLoaderType::Quilt }));
        QCOMPARE(UltimateLoader::usableLoaders(ModLoaderType::Forge).first(), ModLoaderType(ModLoaderType::Forge));
        QCOMPARE(UltimateLoader::usableLoaders(ModLoaderType::Fabric), (QList<ModLoaderType>{ ModLoaderType::Fabric, ModLoaderType::Quilt }));
        QCOMPARE(UltimateLoader::usableLoaders(ModLoaderType::Quilt), (QList<ModLoaderType>{ ModLoaderType::Quilt, ModLoaderType::Fabric }));
        QVERIFY(UltimateLoader::usableLoaders(ModLoaderType::invalid()).isEmpty());
    }

    void theBestBuildComesFirst()
    {
        const auto distance = [](const QStringList& games, const QSet<ModLoaderType>& loaders) {
            return UltimateLoader::distance(games, loaders, "1.21.1", ModLoaderType::NeoForge);
        };
        const QList<int> order{
            distance({ "1.21", "1.21.1" }, { ModLoaderType::Fabric, ModLoaderType::NeoForge }),  // made for it
            distance({ "1.21.1" }, { ModLoaderType::Forge }),
            distance({ "1.21.1" }, { ModLoaderType::Fabric }),
            distance({ "1.21.4" }, { ModLoaderType::NeoForge }),  // the same family of versions
            distance({ "1.20.4" }, { ModLoaderType::NeoForge }),
            distance({ "1.20.1" }, { ModLoaderType::Fabric }),
            distance({ "26.2" }, { ModLoaderType::NeoForge }),  // from newer games less comes along
        };
        QCOMPARE(order.first(), 0);
        QVERIFY(std::ranges::is_sorted(order) && std::ranges::adjacent_find(order) == order.end());
        QCOMPARE(UltimateLoader::distance({ "1.20.1" }, { ModLoaderType::Forge }, "1.20.1", ModLoaderType::NeoForge), 0);
        QCOMPARE(UltimateLoader::distance({ "1.21.1" }, { ModLoaderType::Fabric }, "1.21.1", ModLoaderType::Quilt), 0);
    }

    void agentIsToldWhatIsStarting()
    {
        QCOMPARE(UltimateLoader::agentArgument("1.21.1", ModLoaderType::NeoForge, "21.1.268"),
                 QString("game=1.21.1,loader=neoforge,loaderVersion=21.1.268,side=client"));
        QCOMPARE(UltimateLoader::agentArgument("1.16.5", ModLoaderType::Fabric, "0.19.5"),
                 QString("game=1.16.5,loader=fabric,loaderVersion=0.19.5,side=client"));
        QCOMPARE(UltimateLoader::agentArgument("1.0", ModLoaderType::invalid(), ""), QString("game=1.0,side=client"));
    }

    void reportIsReadByFileName()
    {
        const QByteArray json = R"({"format":1,"version":"0.1.0","host":{"game":"1.21.1","loader":"NeoForge"},"remarks":["No connection."],
            "mods":[{"file":"alt\u00e9.jar","size":20,"id":"old","name":"Old Mod","loader":"Fabric","madeFor":"1.16.5","status":"partial","notes":["The map is off."]},
                    {"file":"new.jar","size":5,"status":"native","notes":[]},{"file":"odd.jar","size":5,"status":"something new","notes":[]}]})";
        const auto report = UltimateLoaderReport::parse(json);
        QVERIFY(report.isValid());
        QCOMPARE(report.remarks(), QStringList{ "No connection." });
        const auto* old = report.find(QString::fromUtf8("alté.jar"), 20);
        QVERIFY(old != nullptr);
        QVERIFY(old->status == UltimateLoaderReport::Status::Partial);
        QCOMPARE(old->notes, QStringList{ "The map is off." });
        QCOMPARE(old->madeFor, QString("Fabric 1.16.5"));
        QVERIFY(report.find("new.jar", 5)->status == UltimateLoaderReport::Status::Native);
        QVERIFY(report.find("odd.jar", 5) == nullptr);
    }

    void reportAboutAnotherFileOfTheSameNameIsIgnored()
    {
        const auto report = UltimateLoaderReport::parse(R"({"format":1,"mods":[{"file":"a.jar","size":20,"status":"native","notes":[]}]})");
        QVERIFY(report.find("a.jar", 20) != nullptr);
        QVERIFY(report.find("a.jar", 21) == nullptr);
        QVERIFY(report.find("b.jar", 20) == nullptr);
    }

    void whatReallyHappenedBeatsTheForecast()
    {
        const auto forecast = UltimateLoaderReport::parse(
            R"({"format":1,"forecast":true,"host":{"game":"1.21.1","loader":"NeoForge","loaderVersion":"21.1.1"},
            "mods":[{"file":"a.jar","size":1,"status":"translated","notes":[]},{"file":"b.jar","size":2,"status":"translated","notes":[]}]})");
        const QByteArray last = R"({"format":1,"host":{"game":"1.21.1","loader":"NeoForge","loaderVersion":"21.1.1"},
            "mods":[{"file":"a.jar","size":1,"status":"partial","notes":["x"]},{"file":"b.jar","size":9,"status":"skipped","notes":[]},{"file":"c.jar","size":3,"status":"native","notes":[]}]})";
        const auto both = forecast.updatedBy(UltimateLoaderReport::parse(last));
        QVERIFY(both.find("a.jar", 1)->status == UltimateLoaderReport::Status::Partial);
        QVERIFY(both.find("b.jar", 2)->status == UltimateLoaderReport::Status::Translated);  // the file has changed since
        QVERIFY(both.find("c.jar", 3) == nullptr);                                            // no longer in the folder
        // A start on another game or loader says nothing about this one.
        const auto other = forecast.updatedBy(UltimateLoaderReport::parse(QByteArray(last).replace("21.1.1", "21.1.2")));
        QVERIFY(other.find("a.jar", 1)->status == UltimateLoaderReport::Status::Translated);
    }

    void aTranslationThatHasNotHappenedIsOnlyAnnounced()
    {
        const QByteArray json = R"({"format":1,"forecast":true,"mods":[{"file":"a.jar","size":1,"status":"translated","notes":[]},{"file":"b.jar","size":1,"status":"native","notes":[]}]})";
        const auto forecast = UltimateLoaderReport::parse(json);
        const auto done = UltimateLoaderReport::parse(QByteArray(json).replace("true", "false"));
        QVERIFY(UltimateLoaderReport::title(*forecast.find("a.jar", 1)) != UltimateLoaderReport::title(*done.find("a.jar", 1)));
        QCOMPARE(UltimateLoaderReport::title(*forecast.find("b.jar", 1)), UltimateLoaderReport::title(*done.find("b.jar", 1)));
    }

    void modsLeftOutAfterACrashCanBeTriedAgain()
    {
        QTemporaryDir game;
        QVERIFY(QDir(game.path()).mkpath("ultimate-loader"));
        QFile file(game.filePath("ultimate-loader/left-out.json"));
        QVERIFY(file.open(QFile::WriteOnly));
        file.write(R"({"help":"x","mods":[{"file":"a.jar","why":"It crashed.","key":"1"},{"file":"b.jar","why":"","key":"2"}]})");
        file.close();
        QCOMPARE(UltimateLoader::leftOut(game.path()), (QStringList{ "a.jar", "b.jar" }));
        QVERIFY(!UltimateLoader::tryAgain(game.path(), { "c.jar" }));
        QVERIFY(UltimateLoader::tryAgain(game.path(), { "a.jar" }));
        QCOMPARE(UltimateLoader::leftOut(game.path()), QStringList{ "b.jar" });
        QVERIFY(UltimateLoader::tryAgain(game.path(), { "b.jar" }));
        QVERIFY(!file.exists());
        QVERIFY(UltimateLoader::leftOut(game.path()).isEmpty());

        // The last start says it was left out. That is over once the player wants it tried again.
        const auto forecast = UltimateLoaderReport::parse(R"({"format":1,"forecast":true,"mods":[{"file":"a.jar","size":1,"status":"translated","notes":[]}]})");
        const auto last = UltimateLoaderReport::parse(R"({"format":1,"mods":[{"file":"a.jar","size":1,"status":"skipped","notes":["It crashed. Delete it from ultimate-loader/left-out.json."]}]})");
        QVERIFY(forecast.updatedBy(last).find("a.jar", 1)->status == UltimateLoaderReport::Status::Translated);
    }

    void unreadableReportsAreNotReports()
    {
        QVERIFY(!UltimateLoaderReport::parse("").isValid());
        QVERIFY(!UltimateLoaderReport::parse("not json").isValid());
        QVERIFY(!UltimateLoaderReport::parse("[]").isValid());
        QVERIFY(!UltimateLoaderReport::parse(R"({"format":99,"mods":[]})").isValid());
    }
};

QTEST_GUILESS_MAIN(UltimateLoaderTest)

#include "UltimateLoader_test.moc"
