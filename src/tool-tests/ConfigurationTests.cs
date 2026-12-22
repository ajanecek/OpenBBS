/*
 * OpenBBS Tool tests
 *
 * Copyright (C) Alex Janecek, 2026.
 *
 * Released under the GPL License, Version 3
 */

using System;
using System.IO;
using System.Linq;
using BBSFW.Model;
using Xunit;

namespace BBSFW.Tests
{
	/// <summary>
	/// cfg.bin, cfg.xml and old.xml are the same files the tests of the Android app use (ConfigurationTest.kt),
	/// built from the same sample configuration. A change to the configuration layout or file format which is
	/// not made in both tools fails here or there.
	/// </summary>
	public class ConfigurationTests
	{
		private static string Resource(string name)
		{
			return Path.Combine(AppContext.BaseDirectory, name);
		}

		private static Configuration Sample(BbsfwConnection.Controller target = BbsfwConnection.Controller.BBS02)
		{
			var c = new Configuration(target)
			{
				UseFreedomUnits = true,
				MaxCurrentAmps = 25,
				CurrentRampAmpsSecond = 11,
				MaxBatteryVolts = 54.6f,
				LowCutoffVolts = 42,
				MaxSpeedKph = 99,
				UseSpeedSensor = true,
				UseShiftSensor = true,
				UsePushWalk = false,
				UsePretension = true,
				PretensionSpeedCutoffKph = 17,
				PretensionCurrentPercent = 4,
				PretensionMode = Configuration.PretensionModeOptions.Backpedal,
				UseTemperatureSensor = Configuration.TemperatureSensor.Controller,
				LightsMode = Configuration.LightsModeOptions.AlwaysOn,
				WheelSizeInch = 27.5f,
				NumWheelSensorSignals = 6,
				PasStartDelayPulses = 5,
				PasStopDelayMilliseconds = 200,
				PasKeepCurrentPercent = 60,
				PasKeepCurrentCadenceRpm = 41,
				ThrottleStartMillivolts = 1000,
				ThrottleEndMillivolts = 3600,
				ThrottleStartPercent = 2,
				ThrottleGlobalSpeedLimit = Configuration.ThrottleGlobalSpeedLimitOptions.Enabled,
				ThrottleGlobalSpeedLimitPercent = 77,
				ShiftInterruptDuration = 600,
				ShiftInterruptCurrentThresholdPercent = 12,
				ShiftSensorDebounceMilliseconds = 14,
				WalkModeDataDisplay = Configuration.WalkModeData.BatteryPercent,
				AssistModeSelection = Configuration.AssistModeSelect.Lights,
				AssistStartupLevel = 4
			};

			for (uint i = 0; i < 10; ++i)
			{
				c.StandardAssistLevels[i] = new Configuration.AssistLevel
				{
					Type = Configuration.AssistFlagsType.Pas | Configuration.AssistFlagsType.Throttle,
					MaxCurrentPercent = 10 + i, MaxThrottlePercent = 20 + i, MaxCadencePercent = 30 + i, MaxSpeedPercent = 40 + i
				};
				c.SportAssistLevels[i] = new Configuration.AssistLevel
				{
					Type = Configuration.AssistFlagsType.Throttle,
					MaxCurrentPercent = 50 + i, MaxThrottlePercent = 60 + i, MaxCadencePercent = 70 + i, MaxSpeedPercent = 80 + i
				};
			}

			return c;
		}

		// All settings as text, to compare configurations and get a readable difference when a test fails.
		private static string Describe(Configuration c)
		{
			var lines = typeof(Configuration).GetFields()
				.Where(f => !f.IsStatic && !f.IsLiteral)
				.SelectMany(f => f.GetValue(c) is Configuration.AssistLevel[] levels
					? levels.Select((l, i) => $"{f.Name}[{i}]={l.Type}/{l.MaxCurrentPercent}/{l.MaxThrottlePercent}/{l.MaxCadencePercent}/{l.MaxSpeedPercent}/{l.TorqueAmplificationFactor}")
					: new[] { $"{f.Name}={f.GetValue(c)}" })
				.ToList();

			lines.Add($"Target={c.Target}");
			Assert.True(lines.Count > 50);

			return string.Join("\n", lines);
		}

		private static Configuration Parse(int version, byte[] buffer, BbsfwConnection.Controller target = BbsfwConnection.Controller.Unknown)
		{
			var c = new Configuration(target);
			return c.ParseFromBuffer(version, buffer) ? c : null;
		}

		private static string Rejected(Configuration c)
		{
			try
			{
				c.Validate();
				return null;
			}
			catch (Exception e)
			{
				return e.Message;
			}
		}

		private static string Normalize(string xml)
		{
			return xml.TrimStart('\uFEFF').Replace("\r\n", "\n").Trim();
		}

		[Fact]
		public void BufferIsIdenticalToAndroidApp()
		{
			var expected = File.ReadAllBytes(Resource("cfg.bin"));
			Assert.Equal(Configuration.GetByteSize(Configuration.CurrentVersion), expected.Length);
			Assert.Equal(157, expected.Length);
			Assert.Equal(expected, Sample().WriteToBuffer());
		}

		[Fact]
		public void ParsesCurrentVersion()
		{
			var buffer = File.ReadAllBytes(Resource("cfg.bin"));
			var parsed = Parse(Configuration.CurrentVersion, buffer, BbsfwConnection.Controller.BBS02);
			Assert.Equal(Describe(Sample()), Describe(parsed));
			Assert.Equal(buffer, parsed.WriteToBuffer());

			// position of the settings added by OpenBBS, as in the firmware's config_t
			Assert.Equal(4, buffer[14]);    // pretension current percent
			Assert.Equal(1, buffer[15]);    // pretension mode
			Assert.Equal(14, buffer[33]);   // shift sensor debounce
		}

		[Fact]
		public void ParsesOlderVersions()
		{
			var sample = Sample(BbsfwConnection.Controller.Unknown);
			sample.PretensionMode = Configuration.PretensionModeOptions.Coast;

			var v8 = File.ReadAllBytes(Resource("cfg.bin")).ToList();

			// OpenBBS 1.1, no pretension mode
			var v7 = v8.ToList();
			v7.RemoveAt(15);
			Assert.Equal(Describe(sample), Describe(Parse(7, v7.ToArray())));

			// OpenBBS 1.0, no pretension current
			var v6 = v7.ToList();
			v6.RemoveAt(14);
			sample.PretensionCurrentPercent = Configuration.DefaultPretensionCurrentPercent;
			Assert.Equal(Describe(sample), Describe(Parse(6, v6.ToArray())));

			// no shift sensor filter time
			var v5 = v6.ToList();
			v5.RemoveAt(31);
			sample.ShiftSensorDebounceMilliseconds = Configuration.DefaultShiftSensorDebounceMilliseconds;
			Assert.Equal(Describe(sample), Describe(Parse(5, v5.ToArray())));

			// bbs-fw 1.5.0, no pretension
			var v4 = v5.ToList();
			v4.RemoveAt(13);
			v4.RemoveAt(12);
			sample.UsePretension = false;
			sample.PretensionSpeedCutoffKph = 0;
			Assert.Equal(152, v4.Count);
			Assert.Equal(Describe(sample), Describe(Parse(4, v4.ToArray())));

			// no lights mode and no global throttle speed limit
			var v3 = v4.ToList();
			v3.RemoveAt(25);
			v3.RemoveAt(24);
			v3.RemoveAt(11);
			sample.LightsMode = Configuration.LightsModeOptions.Default;
			sample.ThrottleGlobalSpeedLimit = Configuration.ThrottleGlobalSpeedLimitOptions.Disabled;
			sample.ThrottleGlobalSpeedLimitPercent = 100;
			Assert.Equal(149, v3.Count);
			Assert.Equal(Describe(sample), Describe(Parse(3, v3.ToArray())));

			// size must match the version
			Assert.Null(Parse(7, v6.ToArray()));
			Assert.Null(Parse(8, v7.ToArray()));
			Assert.Null(Parse(Configuration.MaxVersion + 1, v8.ToArray()));
			Assert.Null(Parse(0, v8.ToArray()));

			for (int version = Configuration.MinVersion; version <= Configuration.MaxVersion; ++version)
			{
				var empty = Parse(version, new byte[Configuration.GetByteSize(version)]);
				Assert.NotNull(empty);
				Assert.Equal(version >= 7 ? 0u : Configuration.DefaultPretensionCurrentPercent, empty.PretensionCurrentPercent);
				Assert.Equal(Configuration.PretensionModeOptions.Coast, empty.PretensionMode);
			}
		}

		[Fact]
		public void ReadsFile()
		{
			var c = new Configuration();
			c.ReadFromFile(Resource("cfg.xml"));

			// units are a setting of the tool, not stored in files
			var expected = Sample();
			expected.UseFreedomUnits = c.UseFreedomUnits;
			Assert.Equal(Describe(expected), Describe(c));
		}

		[Fact]
		public void ReadsOldFileWithDefaults()
		{
			var c = new Configuration(BbsfwConnection.Controller.BBS02);
			c.ReadFromFile(Resource("old.xml"));

			Assert.Equal(25u, c.MaxCurrentAmps);
			Assert.Equal(17u, c.PretensionSpeedCutoffKph);
			Assert.Equal(Configuration.DefaultShiftSensorDebounceMilliseconds, c.ShiftSensorDebounceMilliseconds);
			Assert.Equal(Configuration.DefaultPretensionCurrentPercent, c.PretensionCurrentPercent);
			Assert.Equal(Configuration.PretensionModeOptions.Coast, c.PretensionMode);

			// file has no controller type, the known one is kept
			Assert.Equal(BbsfwConnection.Controller.BBS02, c.Target);
			Assert.Equal(30u, c.MaxCurrentLimitAmps);
		}

		[Fact]
		public void WritesSameFileAsAndroidApp()
		{
			var path = Path.Combine(Path.GetTempPath(), Path.GetRandomFileName());
			try
			{
				Sample().WriteToFile(path);
				Assert.Equal(Normalize(File.ReadAllText(Resource("cfg.xml"))), Normalize(File.ReadAllText(path)));

				var c = new Configuration();
				c.ReadFromFile(path);
				var expected = Sample();
				expected.UseFreedomUnits = c.UseFreedomUnits;
				Assert.Equal(Describe(expected), Describe(c));
			}
			finally
			{
				File.Delete(path);
			}
		}

		[Fact]
		public void Validation()
		{
			Assert.Null(Rejected(Sample()));

			Configuration With(Action<Configuration> change, BbsfwConnection.Controller target = BbsfwConnection.Controller.BBS02)
			{
				var c = Sample(target);
				change(c);
				return c;
			}

			// current limit follows the controller
			Assert.NotNull(Rejected(With(c => c.MaxCurrentAmps = 45)));
			Assert.Null(Rejected(With(c => c.MaxCurrentAmps = 30)));
			Assert.NotNull(Rejected(With(c => c.MaxCurrentAmps = 31)));
			Assert.Null(Rejected(With(c => c.MaxCurrentAmps = 33, BbsfwConnection.Controller.BBSHD)));
			Assert.NotNull(Rejected(With(c => c.MaxCurrentAmps = 34, BbsfwConnection.Controller.BBSHD)));

			Assert.NotNull(Rejected(With(c => c.ThrottleEndMillivolts = 5000)));
			Assert.NotNull(Rejected(With(c => { c.ThrottleStartMillivolts = 2500; c.ThrottleEndMillivolts = 2500; })));
			Assert.NotNull(Rejected(With(c => c.MaxBatteryVolts = 41f)));
			Assert.NotNull(Rejected(With(c => c.WheelSizeInch = float.NaN)));
			Assert.NotNull(Rejected(With(c => c.ShiftSensorDebounceMilliseconds = 0)));
			Assert.NotNull(Rejected(With(c => c.ShiftSensorDebounceMilliseconds = 26)));
			Assert.NotNull(Rejected(With(c => c.PretensionCurrentPercent = 0)));
			Assert.NotNull(Rejected(With(c => c.PretensionCurrentPercent = Configuration.PretensionCurrentLimitPercent + 1)));
			Assert.Null(Rejected(With(c => c.PretensionMode = Configuration.PretensionModeOptions.Coast)));
			Assert.NotNull(Rejected(With(c => c.PretensionMode = (Configuration.PretensionModeOptions)2)));
			Assert.NotNull(Rejected(With(c => c.AssistStartupLevel = 10)));

			// torque sensor assist (bbs-fw on TSDZ2) is not supported
			Assert.Contains("Standard (Level 2)", Rejected(With(c => c.StandardAssistLevels[2].Type |= Configuration.AssistFlagsType.PasTorque)));
			Assert.Contains("Standard (Level 2)", Rejected(With(c => c.StandardAssistLevels[2].Type |= Configuration.AssistFlagsType.PasTorque, BbsfwConnection.Controller.Unknown)));
		}

		[Fact]
		public void TemperatureSensorFollowsController()
		{
			Configuration.TemperatureSensor After(Configuration.TemperatureSensor sensor, BbsfwConnection.Controller target)
			{
				var c = Sample(BbsfwConnection.Controller.Unknown);
				c.UseTemperatureSensor = sensor;
				c.SetTarget(target);
				return c.UseTemperatureSensor;
			}

			Assert.Equal(Configuration.TemperatureSensor.Controller, After(Configuration.TemperatureSensor.All, BbsfwConnection.Controller.BBS02));
			Assert.Equal(Configuration.TemperatureSensor.All, After(Configuration.TemperatureSensor.All, BbsfwConnection.Controller.BBSHD));
			Assert.Equal(Configuration.TemperatureSensor.Disabled, After(Configuration.TemperatureSensor.Motor, BbsfwConnection.Controller.BBS02));
		}
	}
}
