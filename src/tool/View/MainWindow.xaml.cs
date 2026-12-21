using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Navigation;
using System.Windows.Shapes;

namespace BBSFW
{
	/// <summary>
	/// Interaction logic for MainWindow.xaml
	/// </summary>
	public partial class MainWindow : Window
	{
		public MainWindow()
		{
			InitializeComponent();

			// Last line of defense, show error instead of terminating with unsaved changes.
			Application.Current.DispatcherUnhandledException += (s, e) =>
			{
				MessageBox.Show("Unexpected error:\n\n" + e.Exception.Message, "Error", MessageBoxButton.OK, MessageBoxImage.Error);
				e.Handled = true;
			};
		}
	}
}
