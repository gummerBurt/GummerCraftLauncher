/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.shared;

import java.io.File;
import javax.swing.*;
import javax.swing.filechooser.*;

public class SharedData {
	private static volatile File documents;

	public static File getFileChooseDefaultDir() {
		// Папка "Документи" через FileSystemView напряму. Раніше тут створювався JFileChooser лише заради getFileSystemView():
		// він будує модель вікна вибору файлів і перебирає вміст робочого стола (читає атрибути ярликів .lnk) - пісочниці показували це як
		// "лаунчер читає ярлики на робочому столі". Результат той самий (FileSystemView.getDefaultDirectory), тож шлях до наявних установок не змінюється.
		// 06.12.2026 (аудит мікрозатримок): на Windows кожен виклик чекає системний потік оболонки (COM), а BootstrapConfig.get() кличе
		// його двічі; так було на кожному відкритті налаштувань у потоці інтерфейсу (проба: ~10 мс очікування). Тека "Документи" за час
		// роботи лаунчера не міняється, тож один раз на процес.
		File d = documents;
		if (d == null) documents = d = FileSystemView.getFileSystemView().getDefaultDirectory();
		return d;
	}
}
