package com.glowingcat;

import static org.junit.Assert.*;

import org.junit.Test;

public class HeadingNumberingTest {

    private static String renumber(String md) {
        return String.join("\n", HeadingNumbering.renumber(md.split("\n", -1), "Table of Contents").lines());
    }

    @Test
    public void numbersAlreadyInOrderAreUnchanged() {
        String md = "## 1. What is the Command Line?\n## 2. Anatomy of a Command\n### 2.1 Options\n";
        HeadingNumbering.Result r = HeadingNumbering.renumber(md.split("\n", -1), "Table of Contents");
        assertFalse(r.changed());
        assertEquals(md, String.join("\n", r.lines()));
    }

    @Test
    public void topLevelNumbersFollowDocumentOrder() {
        assertEquals("## 1. B\ntext\n## 2. A\n## 3. C\n",
                renumber("## 2. B\ntext\n## 1. A\n## 7. C\n"));
    }

    @Test
    public void legalNumbersFollowParentAndOrder() {
        assertEquals("## 1. A\n### 1.1 X\n### 1.2 Y\n#### 1.2.1. Z\n#### 1.2.2. W\n## 2. B\n### 2.1 V\n",
                renumber("## 1. A\n### 1.1 X\n### 1.3 Y\n#### 1.3.1. Z\n#### 1.3.5. W\n## 2. B\n### 1.4 V\n"));
    }

    @Test
    public void unnumberedHeadingsAreLeftAlone() {
        assertEquals("## Introduction\n## 1. A\n### Notes\n## 2026 Plans\n## 2. B\n",
                renumber("## Introduction\n## 3. A\n### Notes\n## 2026 Plans\n## 5. B\n"));
    }

    @Test
    public void tocHeadingAndCodeBlocksAreSkipped() {
        assertEquals("## Table of Contents\n```\n## 9. not a heading\n```\n## 1. A\n",
                renumber("## Table of Contents\n```\n## 9. not a heading\n```\n## 4. A\n"));
    }

    @Test
    public void anchorLinksFollowRenumberedHeadings() {
        String out = renumber("See [anatomy](#3-anatomy) and [x](#other).\n"
                + "[ref]: #3-anatomy\n## 3. Anatomy\n```\n[code](#3-anatomy)\n```\n");
        assertEquals("See [anatomy](#1-anatomy) and [x](#other).\n"
                + "[ref]: #1-anatomy\n## 1. Anatomy\n```\n[code](#3-anatomy)\n```\n", out);
    }

    @Test
    public void tocItems() {
        assertEquals("1. [What is the Command Line?](#1-what-is-the-command-line)",
                HeadingNumbering.tocItem(2, "1. What is the Command Line?"));
        assertEquals("- 1.3.2 [Pipes](#132-pipes)", HeadingNumbering.tocItem(4, "1.3.2 Pipes"));
        assertEquals("- 1.1. [Shells](#11-shells)", HeadingNumbering.tocItem(3, "1.1. Shells"));
        assertEquals("- [Introduction](#introduction)", HeadingNumbering.tocItem(2, "Introduction"));
        assertEquals("- [2026 Plans](#2026-plans)", HeadingNumbering.tocItem(2, "2026 Plans"));
    }
}
