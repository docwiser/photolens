package com.photolens.ui.screens.onboarding

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private data class OnboardingPage(
    val title: String,
    val description: String,
    val imageUrl: String? = null,
    val icon: ImageVector? = null,
    val features: List<String> = emptyList()
)

private val pages = listOf(
    OnboardingPage(
        title = "Welcome to PhotoLens",
        description = "Your intelligent, offline AI photo gallery — designed to describe your world and make every memory accessible to everyone.",
        imageUrl = "https://photolens.susantswain.com/photolens.png"
    ),
    OnboardingPage(
        title = "Your Smart Gallery",
        description = "Browse all your photos in a beautiful gallery. PhotoLens automatically organises them into smart AI collections based on scenes, moods, and categories.",
        icon = Icons.Default.Collections,
        features = listOf(
            "Grid and list views",
            "Smart AI-powered collections",
            "Albums, favourites & secure vault",
            "Powerful search and filter"
        )
    ),
    OnboardingPage(
        title = "AI That Sees for You",
        description = "PhotoLens runs a powerful AI model entirely on your device — no internet needed — to describe every photo in natural language, in your chosen language.",
        icon = Icons.Default.AutoAwesome,
        features = listOf(
            "Fully offline AI descriptions",
            "50+ languages supported",
            "Brief, balanced, or detailed mode",
            "Auto-describe as you scroll"
        )
    ),
    OnboardingPage(
        title = "Ask, Read & Listen",
        description = "Tap any photo to ask the AI questions about it, extract visible text in one tap, or have descriptions read aloud — perfect for eyes-free use.",
        icon = Icons.Default.QuestionAnswer,
        features = listOf(
            "Natural language Q&A about photos",
            "One-tap OCR text extraction",
            "Text-to-speech reader",
            "Voice input support"
        )
    ),
    OnboardingPage(
        title = "Made with love by Susant Swain",
        description = "Hi, I'm Susant — a developer passionate about making technology accessible to everyone. PhotoLens is free and open to all. I hope it helps you see the world more clearly.",
        imageUrl = "https://storage.susantswain.com/photos/susant-photo.jpg"
    )
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(onComplete: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Skip button
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onComplete) { Text("Skip") }
            }

            // Page content
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { index ->
                PageContent(pages[index])
            }

            // Dot indicators
            Row(
                Modifier.padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(pages.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        Modifier
                            .size(if (selected) 10.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant
                            )
                    )
                }
            }

            // Navigation buttons
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pagerState.currentPage > 0) {
                    OutlinedButton(
                        onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) } },
                        modifier = Modifier.weight(1f)
                    ) { Text("Previous") }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                if (pagerState.currentPage < pages.size - 1) {
                    Button(
                        onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) } },
                        modifier = Modifier.weight(1f)
                    ) { Text("Next") }
                } else {
                    Button(
                        onClick = onComplete,
                        modifier = Modifier.weight(1f)
                    ) { Text("Get Started") }
                }
            }
        }
    }
}

@Composable
private fun PageContent(page: OnboardingPage) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp)
            .padding(top = 16.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        when {
            page.imageUrl != null -> AsyncImage(
                model = page.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(120.dp).clip(CircleShape)
            )
            page.icon != null -> Box(
                Modifier
                    .size(100.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    page.icon,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        Text(
            text = page.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(14.dp))

        Text(
            text = page.description,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = MaterialTheme.typography.bodyMedium.lineHeight
        )

        if (page.features.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                page.features.forEach { feature ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(feature, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
