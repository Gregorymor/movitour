"""Import the independent meter's core and regression cases. Argument: gps directory."""
import sys
from pathlib import Path
root = Path(__file__).resolve().parent
for name in "Compare Meter Track Stillness FixHealth FixWindow TestProbe TestFixHealth TestWaitGap TestStillness".split():
    source = (Path(sys.argv[1]) / (name + ".java")).read_text()
    dest = "tests" if name.startswith("Test") else "app/src/main/java/com/movitour/driver/meter"
    (root / dest / (name + ".java")).write_text(source.replace("package ec.viper.taximetro.gps;", "package com.movitour.driver.meter;"))
