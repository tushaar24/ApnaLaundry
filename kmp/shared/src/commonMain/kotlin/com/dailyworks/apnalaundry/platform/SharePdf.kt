package com.dailyworks.apnalaundry.platform

/**
 * "Download": the bill as a one-page PDF ([fileName], [widthPt] × [heightPt] points) in the
 * system share sheet — save to Files, print, or send (Android: PdfDocument + ACTION_SEND
 * application/pdf). The page is the bill picture [png] drawn edge to edge (Skia has no PDF
 * backend here, so the page is the 3× picture rather than vector text). iOS:
 * UIGraphicsPDFRenderer + UIActivityViewController; desktop: a temp file.
 */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
expect fun sharePdf(png: ByteArray, widthPt: Float, heightPt: Float, fileName: String)
