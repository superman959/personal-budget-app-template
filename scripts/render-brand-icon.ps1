param(
    [string]$OutputPath = (Join-Path $PSScriptRoot "..\brand\personal-budget-icon-1024.png")
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

function New-RoundedRectanglePath {
    param(
        [System.Drawing.RectangleF]$Bounds,
        [float]$Radius
    )

    $path = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $diameter = $Radius * 2
    $arc = [System.Drawing.RectangleF]::new($Bounds.X, $Bounds.Y, $diameter, $diameter)
    $path.AddArc($arc, 180, 90)
    $arc.X = $Bounds.Right - $diameter
    $path.AddArc($arc, 270, 90)
    $arc.Y = $Bounds.Bottom - $diameter
    $path.AddArc($arc, 0, 90)
    $arc.X = $Bounds.X
    $path.AddArc($arc, 90, 90)
    $path.CloseFigure()
    return $path
}

$resolvedOutput = [System.IO.Path]::GetFullPath($OutputPath)
$outputDirectory = [System.IO.Path]::GetDirectoryName($resolvedOutput)
[System.IO.Directory]::CreateDirectory($outputDirectory) | Out-Null

$bitmap = [System.Drawing.Bitmap]::new(1024, 1024, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$graphics = [System.Drawing.Graphics]::FromImage($bitmap)
$graphics.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$graphics.Clear([System.Drawing.ColorTranslator]::FromHtml("#16302B"))

$mintBrush = [System.Drawing.SolidBrush]::new([System.Drawing.ColorTranslator]::FromHtml("#BCE8D5"))
$inkBrush = [System.Drawing.SolidBrush]::new([System.Drawing.ColorTranslator]::FromHtml("#16302B"))

$walletPath = New-RoundedRectanglePath -Bounds ([System.Drawing.RectangleF]::new(190, 235, 644, 554)) -Radius 78
$shortBarPath = New-RoundedRectanglePath -Bounds ([System.Drawing.RectangleF]::new(292, 358, 292, 92)) -Radius 46
$longBarPath = New-RoundedRectanglePath -Bounds ([System.Drawing.RectangleF]::new(292, 535, 430, 92)) -Radius 46

$graphics.FillPath($mintBrush, $walletPath)
$graphics.FillPath($inkBrush, $shortBarPath)
$graphics.FillPath($inkBrush, $longBarPath)
$bitmap.Save($resolvedOutput, [System.Drawing.Imaging.ImageFormat]::Png)

$longBarPath.Dispose()
$shortBarPath.Dispose()
$walletPath.Dispose()
$inkBrush.Dispose()
$mintBrush.Dispose()
$graphics.Dispose()
$bitmap.Dispose()

Write-Output $resolvedOutput
