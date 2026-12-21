using BBSFW.Model;
using BBSFW.ViewModel.Base;
using Microsoft.Win32;
using System;
using System.Reflection;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Input;

namespace BBSFW.ViewModel
{

	public class MainViewModel : ObservableObject
	{

		public ConfigurationViewModel ConfigVm { get; private set; }

		public ConnectionViewModel ConnectionVm { get; private set; }

		public SystemViewModel SystemVm { get; private set; }

		public AssistLevelsViewModel AssistLevelsVm { get; private set; }

		public CalibrationViewModel CalibrationVm { get; private set; }

		public EventLogViewModel EventLogVm { get; private set; }



		public ICommand OpenConfigCommand
		{
			get { return new DelegateCommand(OnOpenConfig); }
		}

		public ICommand SaveConfigCommand
		{
			get { return new DelegateCommand(OnSaveConfig); }
		}

		public ICommand SaveLogCommand
		{
			get { return new DelegateCommand(OnSaveLog); }
		}

		public ICommand ReadFlashCommand
		{
			get { return new DelegateCommand(OnReadFlash); }
		}

		public ICommand WriteFlashCommand
		{
			get { return new DelegateCommand(OnWriteFlash); }
		}

		public ICommand ResetFlashCommand
		{
			get { return new DelegateCommand(OnResetFlash); }
		}

		public ICommand ExitCommand
		{
			get { return new DelegateCommand(OnExit); }
		}

		public ICommand ShowAboutCommand
		{
			get { return new DelegateCommand(OnShowAbout); }
		}



		public MainViewModel()
		{
			ConfigVm = new ConfigurationViewModel();

			ConnectionVm = new ConnectionViewModel();
			SystemVm = new SystemViewModel(ConfigVm);
			AssistLevelsVm = new AssistLevelsViewModel(ConfigVm);
			CalibrationVm = new CalibrationViewModel(ConnectionVm);
			EventLogVm = new EventLogViewModel();


			ConnectionVm.EventLogReceived += EventLogVm.AddEvent;
			ConnectionVm.PropertyChanged += (s, e) =>
			{
				// ConfigVersion is the last property set when a connection is established
				if (e.PropertyName == nameof(ConnectionViewModel.ConfigVersion) && ConnectionVm.IsConnected)
				{
					Application.Current?.Dispatcher.BeginInvoke(new Action(() => ConfigVm.SetTarget(ConnectionVm.Controller)));
				}
			};
		}


		private void OnSaveLog()
		{
			var dialog = new SaveFileDialog();

			dialog.Filter = "Log File|*.log";
			dialog.Title = "Save Log";
			dialog.FileName = "bbsfw.log";

			var result = dialog.ShowDialog();
			if (result.HasValue && result.Value)
			{
				try
				{
					EventLogVm.ExportLog(dialog.FileName);
				}
				catch(Exception e)
				{
					MessageBox.Show(e.Message, "Error", MessageBoxButton.OK, MessageBoxImage.Error);
				}
			}
		}

		private void OnOpenConfig()
		{
			var dialog = new OpenFileDialog();
			dialog.Filter = "XML File|*.xml";
			dialog.Title = "Open Configuration";

			var result = dialog.ShowDialog();
			if (result.HasValue && result.Value)
			{
				try
				{
					ConfigVm.ReadConfiguration(dialog.FileName);
				}
				catch (Exception e)
				{
					MessageBox.Show(e.Message, "Error", MessageBoxButton.OK, MessageBoxImage.Error);
				}
			}
		}

		private void OnSaveConfig()
		{
			if (!ValidateConfig())
			{
				return;
			}

			var dialog = new SaveFileDialog();

			dialog.Filter = "XML File|*.xml";
			dialog.Title = "Save Configuration";
			dialog.FileName = "bbsfw.xml";

			var result = dialog.ShowDialog();
			if (result.HasValue && result.Value)
			{
				try
				{
					ConfigVm.WriteConfiguration(dialog.FileName);
				}
				catch (Exception e)
				{
					MessageBox.Show(e.Message, "Error", MessageBoxButton.OK, MessageBoxImage.Error);
				}
			}
		}

		// Serial port errors (adapter unplugged, port closed) must not crash the application.
		private bool _busy = false;
		private async Task RunGuarded(Func<Task> action)
		{
			if (_busy)
			{
				return;
			}

			_busy = true;
			try
			{
				await action();
			}
			catch (Exception e)
			{
				MessageBox.Show("Communication with controller failed, check connection and reconnect.\n\n" + e.Message, "Error", MessageBoxButton.OK, MessageBoxImage.Error);
			}
			finally
			{
				_busy = false;
			}
		}
		private async void OnReadFlash()
		{
			await RunGuarded(OnReadFlashAsync);
		}
		private async Task OnReadFlashAsync()
		{
			if (!ConnectionVm.IsConnected)
			{
				return;
			}

			if (!VerifyConfigVersionForRead())
			{
				return;
			}

			var res = await ConnectionVm.GetConnection().ReadConfiguration(TimeSpan.FromSeconds(5));
			if (!res.Timeout && res.Result != null)
			{
				ConfigVm.UpdateFrom(res.Result);
				ConfigVm.SetTarget(ConnectionVm.Controller);
			}
			else
			{
				MessageBox.Show("Failed to read configuration from flash, timeout occured.", "Error", MessageBoxButton.OK, MessageBoxImage.Error);
			}
		}

		private async void OnWriteFlash()
		{
			await RunGuarded(OnWriteFlashAsync);
		}
		private async Task OnWriteFlashAsync()
		{
			if (!ConnectionVm.IsConnected)
			{
				return;
			}

			// Limits depend on controller type, always validate against the connected controller.
			ConfigVm.SetTarget(ConnectionVm.Controller);
			if (!ValidateConfig())
			{
				return;
			}

			if (!VerifyConfigVersionForWrite())
			{
				return;
			}

			var res = await ConnectionVm.GetConnection().WriteConfiguration(ConfigVm.GetConfig(), TimeSpan.FromSeconds(5));
			if (!res.Timeout)
			{
				if (res.Result)
				{
					MessageBox.Show("Configuration written.\n\nPower cycle the controller (turn the display off and on, or disconnect the battery) before riding, several settings are only applied at startup.", "Success", MessageBoxButton.OK, MessageBoxImage.Information);
				}
				else
				{
					MessageBox.Show("Controller rejected the configuration or failed to store it. Check that all values are within limits and try again.", "Error", MessageBoxButton.OK, MessageBoxImage.Error);
				}
			}
			else
			{
				MessageBox.Show("Failed to write configuration to flash, timeout occured.", "Error", MessageBoxButton.OK, MessageBoxImage.Error);
			}
		}

		private async void OnResetFlash()
		{
			await RunGuarded(OnResetFlashAsync);
		}
		private async Task OnResetFlashAsync()
		{
			if (!ConnectionVm.IsConnected)
			{
				return;
			}

			if (MessageBox.Show("This will erase the configuration stored in the controller and replace it with default values.\n\nContinue?",
				"Reset Configuration", MessageBoxButton.YesNo, MessageBoxImage.Warning, MessageBoxResult.No) != MessageBoxResult.Yes)
			{
				return;
			}
			var res = await ConnectionVm.GetConnection().ResetConfiguration(TimeSpan.FromSeconds(5));
			if (!res.Timeout)
			{
				if (res.Result)
				{
					await OnReadFlashAsync();
				}
				else
				{
					MessageBox.Show("Failed to reset configuration, try again.", "Error", MessageBoxButton.OK, MessageBoxImage.Error);
				}
			}
			else
			{
				MessageBox.Show("Failed to reset configuration, timeout occured.", "Error", MessageBoxButton.OK, MessageBoxImage.Error);
			}
		}


		private void OnShowAbout()
		{
			var version = Assembly.GetExecutingAssembly().GetName().Version;
			MessageBox.Show($"OpenBBS Tool {version.Major}.{version.Minor}.{version.Build}\n\nOpenBBS by Alex Janecek, developed with assistance from Claude (Anthropic).\n\nBased on bbs-fw by Daniel Nilsson\nhttps://github.com/danielnilsson9/bbs-fw\n\nReleased under the GPL License, Version 3.", "About OpenBBS Tool", MessageBoxButton.OK, MessageBoxImage.Information);
		}

		private void OnExit()
		{
			Application.Current.Shutdown();
		}

		private bool VerifyConfigVersionForRead()
		{
			bool openBbs = ConnectionVm.GetConnection().IsOpenBbs;
			int version = ConnectionVm.ConfigVersion;

			// Config versions below OpenBbsMinVersion are shared with upstream bbs-fw and can be read from either.
			bool supported = version >= Configuration.MinVersion && version <= Configuration.MaxVersion &&
				(openBbs || version < Configuration.OpenBbsMinVersion);

			if (!supported)
			{
				MessageBox.Show("The configuration format of firmware " + ConnectionVm.FirmwareVersion + " is not supported by this version of OpenBBS Tool, configuration can not be read from flash.", "Error", MessageBoxButton.OK, MessageBoxImage.Error);
				return false;
			}

			return true;
		}

		private bool VerifyConfigVersionForWrite()
		{
			if (!ConnectionVm.GetConnection().IsOpenBbs || ConnectionVm.ConfigVersion != Configuration.CurrentVersion)
			{
				MessageBox.Show("Configuration can only be written to a controller running the OpenBBS firmware version matching this tool. Connected controller runs " + ConnectionVm.FirmwareVersion + ".\n\nConfiguration can still be read from it and saved to file, flash OpenBBS firmware and then write the configuration.", "Error", MessageBoxButton.OK, MessageBoxImage.Error);
				return false;
			}

			return true;
		}

		private bool ValidateConfig()
		{
			try
			{
				ConfigVm.GetConfig().Validate();
				return true;
			}
			catch (Exception e)
			{
				MessageBox.Show(e.Message, "Validation Error", MessageBoxButton.OK, MessageBoxImage.Error);
			}

			return false;
		}

	}
}
