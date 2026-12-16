# Glance creates the widget's refresh callback from its class name.
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
