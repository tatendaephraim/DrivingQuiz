package com.example.drivingquiz // Make sure this matches your package name

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.drivingquiz.ui.theme.DrivingQuizTheme // Replace with your theme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke

// --- DATA MODEL AND SAMPLE DATA ---
// (No changes from the previous version)

enum class QuestionTopic {
    SIGNS, RULES, MANEUVERS
}

data class Question(
    val text: String,
    val options: List<String>,
    val correctAnswerIndex: Int,
    @DrawableRes val imageRes: Int? = null,
    val topic: QuestionTopic
)

object QuizData {
    // !! IMPORTANT !!
    // Add drawables named 'ic_stop_sign', 'ic_yield_sign',
    // 'ic_parking_uphill', and 'ic_lane_change' to your res/drawable folder.
    private val allQuestions = listOf(
        Question(
            text = "What does this sign mean?",
            options = listOf("Stop", "Yield", "Slow Down", "No Entry"),
            correctAnswerIndex = 0,
            imageRes = R.drawable.ic_stop_sign, // Make sure this file exists
            topic = QuestionTopic.SIGNS
        ),
        Question(
            text = "What does this sign mean?",
            options = listOf("Stop", "Warning", "School Zone", "Yield"),
            correctAnswerIndex = 3,
            imageRes = R.drawable.ic_yield_sign, // Make sure this file exists
            topic = QuestionTopic.SIGNS
        ),
        Question(
            text = "A solid yellow traffic light means:",
            options = listOf("Stop immediately", "Speed up", "Prepare to stop, light is turning red", "Proceed with caution"),
            correctAnswerIndex = 2,
            topic = QuestionTopic.RULES
        ),
        Question(
            text = "When parking uphill with a curb, turn your wheels:",
            options = listOf("Towards the curb", "Away from the curb", "Straight", "It doesn't matter"),
            correctAnswerIndex = 1,
            imageRes = R.drawable.ic_parking_uphill, // Make sure this file exists
            topic = QuestionTopic.MANEUVERS
        ),
        Question(
            text = "Before changing lanes, you should:",
            options = listOf("Check mirrors", "Check blind spot", "Signal", "All of the above"),
            correctAnswerIndex = 3,
            imageRes = R.drawable.ic_lane_change, // Make sure this file exists
            topic = QuestionTopic.MANEUVERS
        ),
        Question(
            text = "What is the speed limit in a residential area unless posted otherwise?",
            options = listOf("20 mph", "25 mph", "30 mph", "35 mph"),
            correctAnswerIndex = 1,
            topic = QuestionTopic.RULES
        ),
        Question(
            text = "A flashing red light should be treated as:",
            options = listOf("A stop sign", "A yield sign", "A warning sign", "A broken light"),
            correctAnswerIndex = 0,
            topic = QuestionTopic.RULES
        )
    )

    fun getShuffledQuestions(
        topic: QuestionTopic? = null,
        count: Int? = null
    ): List<Question> {
        var questionSet = if (topic != null) {
            allQuestions.filter { it.topic == topic }
        } else {
            allQuestions
        }

        questionSet = questionSet.shuffled()

        if (count != null && count > 0 && count < questionSet.size) {
            questionSet = questionSet.take(count)
        }

        return questionSet
    }
}

// --- NAVIGATION ---
// (No changes)

sealed class Screen(val route: String) {
    object Home : Screen("home")
    object StudyGuide : Screen("study_guide")
    object TimedTestSetup : Screen("timed_test_setup")
    object Quiz : Screen("quiz/{timeLimit}") {
        fun createRoute(timeLimit: Int) = "quiz/$timeLimit"
    }
    object Result : Screen("result/{score}/{total}") {
        fun createRoute(score: Int, total: Int) = "result/$score/$total"
    }
}

object ActiveQuizHolder {
    var questions: List<Question> = emptyList()
}


// --- VIEWMODEL ---
// (No changes)

data class QuizUiState(
    val currentQuestionIndex: Int = 0,
    val selectedOptionIndex: Int? = null,
    val score: Int = 0,
    val timeLeftInSeconds: Int = 0,
    val quizFinished: Boolean = false
)

class QuizViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(QuizUiState())
    val uiState: StateFlow<QuizUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private val questions: List<Question> = ActiveQuizHolder.questions

    fun startQuiz(timeLimitInSeconds: Int) {
        _uiState.value = QuizUiState(timeLeftInSeconds = timeLimitInSeconds)
        if (timeLimitInSeconds > 0) {
            startTimer()
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (_uiState.value.timeLeftInSeconds > 0 && !_uiState.value.quizFinished) {
                delay(1000)
                _uiState.update { it.copy(timeLeftInSeconds = it.timeLeftInSeconds - 1) }
            }
            if (_uiState.value.timeLeftInSeconds == 0) {
                finishQuiz()
            }
        }
    }

    fun selectOption(index: Int) {
        _uiState.update { it.copy(selectedOptionIndex = index) }
    }

    fun nextQuestion() {
        val currentState = _uiState.value
        val currentQuestion = questions[currentState.currentQuestionIndex]

        val newScore = if (currentState.selectedOptionIndex == currentQuestion.correctAnswerIndex) {
            currentState.score + 1
        } else {
            currentState.score
        }

        if (currentState.currentQuestionIndex < questions.size - 1) {
            _uiState.update {
                it.copy(
                    currentQuestionIndex = it.currentQuestionIndex + 1,
                    selectedOptionIndex = null,
                    score = newScore
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    score = newScore,
                    quizFinished = true
                )
            }
            timerJob?.cancel()
        }
    }

    private fun finishQuiz() {
        timerJob?.cancel()
        _uiState.update { it.copy(quizFinished = true) }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
    }
}


// --- MAIN ACTIVITY & APP SCAFFOLD ---
// (No changes)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DrivingQuizTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    DrivingQuizApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrivingQuizApp() {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            AppDrawerContent(navController = navController, scope = scope, drawerState = drawerState)
        }
    ) {
        AppScaffold(
            navController = navController,
            scope = scope,
            drawerState = drawerState
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScaffold(
    navController: NavHostController,
    scope: CoroutineScope,
    drawerState: DrawerState
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Driving Quiz") },
                navigationIcon = {
                    IconButton(onClick = {
                        scope.launch {
                            drawerState.apply {
                                if (isClosed) open() else close()
                            }
                        }
                    }) {
                        Icon(Icons.Default.Menu, contentDescription = "Menu")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            )
        }
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues)) {
            AppNavHost(navController = navController)
        }
    }
}

@Composable
fun AppNavHost(navController: NavHostController) {
    NavHost(navController = navController, startDestination = Screen.Home.route) {
        composable(Screen.Home.route) {
            HomeScreen(navController = navController)
        }
        composable(Screen.StudyGuide.route) {
            StudyGuideScreen()
        }
        composable(Screen.TimedTestSetup.route) {
            TimedTestSetupScreen(navController = navController)
        }
        composable(
            route = Screen.Quiz.route,
            arguments = listOf(navArgument("timeLimit") { type = NavType.IntType })
        ) { backStackEntry ->
            val timeLimit = backStackEntry.arguments?.getInt("timeLimit") ?: 0
            val quizViewModel: QuizViewModel = viewModel()

            QuizScreen(
                viewModel = quizViewModel,
                timeLimitInSeconds = timeLimit,
                onQuizFinished = { score, total ->
                    navController.navigate(Screen.Result.createRoute(score, total)) {
                        popUpTo(Screen.Home.route)
                    }
                }
            )
        }
        composable(
            route = Screen.Result.route,
            arguments = listOf(
                navArgument("score") { type = NavType.IntType },
                navArgument("total") { type = NavType.IntType }
            )
        ) { backStackEntry ->
            val score = backStackEntry.arguments?.getInt("score") ?: 0
            val total = backStackEntry.arguments?.getInt("total") ?: 0
            ResultScreen(
                score = score,
                totalQuestions = total,
                onRestartClicked = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Home.route) { inclusive = true }
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDrawerContent(
    navController: NavController,
    scope: CoroutineScope,
    drawerState: DrawerState
) {
    ModalDrawerSheet {
        Text(
            "Study Menu",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(16.dp)
        )
        Divider(modifier = Modifier.padding(horizontal = 16.dp))
        NavigationDrawerItem(
            icon = { Icon(Icons.Default.Menu, contentDescription = "Home") },
            label = { Text("Home") },
            selected = false,
            onClick = {
                navController.navigate(Screen.Home.route)
                scope.launch { drawerState.close() }
            },
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )
        NavigationDrawerItem(
            icon = { Icon(Icons.Default.Person, contentDescription = "Study Guide") },
            label = { Text("Study Guide") },
            selected = false,
            onClick = {
                navController.navigate(Screen.StudyGuide.route)
                scope.launch { drawerState.close() }
            },
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )
    }
}

// --- SCREENS (REDESIGNED) ---

/**
 * ### REDESIGNED Home Screen
 * Uses clickable Cards for a more visual and descriptive test selection.
 */
@Composable
fun HomeScreen(navController: NavController) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Text(
                "Welcome!",
                style = MaterialTheme.typography.headlineLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
            Text(
                "Select a test to begin",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
            )
        }

        item {
            TestOptionCard(
                icon = Icons.Default.PlayArrow,
                title = "Quick Test",
                description = "5 random questions to test your knowledge.",
                onClick = {
                    ActiveQuizHolder.questions = QuizData.getShuffledQuestions(count = 5)
                    navController.navigate(Screen.Quiz.createRoute(timeLimit = 0))
                }
            )
        }

        item {
            TestOptionCard(
                icon = Icons.Default.Star,
                title = "Timed Test",
                description = "Complete all questions against the clock.",
                onClick = {
                    navController.navigate(Screen.TimedTestSetup.route)
                }
            )
        }

        item {
            TestOptionCard(
                icon = Icons.Default.AddCircle,
                title = "Topic Test: Road Signs",
                description = "Focus specifically on road sign identification.",
                onClick = {
                    ActiveQuizHolder.questions = QuizData.getShuffledQuestions(topic = QuestionTopic.SIGNS)
                    navController.navigate(Screen.Quiz.createRoute(timeLimit = 0))
                }
            )
        }
    }
}

/**
 * A new composable for the home screen options.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestOptionCard(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * ### REDESIGNED Time Test Setup
 * Uses a Card to group the radio button options visually.
 */
@Composable
fun TimedTestSetupScreen(navController: NavController) {
    var selectedTime by rememberSaveable { mutableStateOf(60) } // Default 1 minute
    val timeOptions = mapOf("1 Minute" to 60, "3 Minutes" to 180, "5 Minutes" to 300)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Select Time Limit", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(24.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                timeOptions.forEach { (label, seconds) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = (seconds == selectedTime),
                                onClick = { selectedTime = seconds },
                                role = Role.RadioButton
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = (seconds == selectedTime),
                            onClick = null
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            onClick = {
                ActiveQuizHolder.questions = QuizData.getShuffledQuestions()
                navController.navigate(Screen.Quiz.createRoute(timeLimit = selectedTime))
            }
        ) {
            Text("Start Timed Test", fontSize = 16.sp)
        }
    }
}

/**
 * ### REDESIGNED Study Guide
 * Uses Cards for each section to create visual separation and hierarchy.
 */
@Composable
fun StudyGuideScreen() {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                "Driving Study Guide",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        // --- Corrected Section 1 ---
        // Removed the extra 'string = "..."' parameter
        item {
            StudyGuideSection(
                title = "Section 1: Road Signs",
                content = "Red Octagon: STOP. You must come to a complete stop.\n" +
                        "Red Triangle (inverted): YIELD. You must slow down and be prepared to stop for oncoming traffic.\n" +
                        "Yellow Diamond: WARNING. Indicates potential hazards ahead (e.g., curves, crosswalks).\n" +
                        "White Rectangle: REGULATORY. States laws or rules (e.g., speed limits)."
            )
        }

        // --- Corrected Section 2 ---
        // Combined the two strings into one 'content' parameter
        item {
            StudyGuideSection(
                title = "Section 2: Traffic Lights",
                content = "Solid Red: Stop. Do not proceed.\n" +
            "Solid Yellow: Caution. The light is about to turn red. Stop if you can do so safely.\n" +
                    "Solid Green: Go. Proceed if the intersection is clear.\n" +
                    "Flashing Red: Treat as a STOP sign.\n" +
                    "Flashing Yellow: Treat as a YIELD sign. Proceed with caution."
            )
        }

        // --- Corrected Section 3 ---
        // Removed the extra 'string = "..."' parameter
        item {
            StudyGuideSection(
                title = "Section 3: Parking",
                content = "Uphill with Curb: Turn wheels AWAY from the curb.\n" +
                        "Downhill with Curb: Turn wheels TOWARDS the curb.\n" +
                        "No Curb (Uphill or Downhill): Turn wheels TOWARDS the edge of the road."
            )
        }
    }
}

@Composable
fun StudyGuideSection(title: String, content: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = content, // This now correctly matches the String type
                style = MaterialTheme.typography.bodyLarge,
                lineHeight = 24.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * ### REDESIGNED Quiz Screen
 * Adds a LinearProgressIndicator, styles the timer, and uses OutlinedCards for options.
 */
@Composable
fun QuizScreen(
    viewModel: QuizViewModel,
    timeLimitInSeconds: Int,
    onQuizFinished: (Int, Int) -> Unit
) {
    LaunchedEffect(key1 = true) {
        viewModel.startQuiz(timeLimitInSeconds)
    }

    val uiState by viewModel.uiState.collectAsState()
    val questions = ActiveQuizHolder.questions

    if (questions.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Error: No questions loaded.")
        }
        return
    }

    val currentQuestion = questions[uiState.currentQuestionIndex]
    val progress = (uiState.currentQuestionIndex + 1) / questions.size.toFloat()

    LaunchedEffect(uiState.quizFinished) {
        if (uiState.quizFinished) {
            onQuizFinished(uiState.score, questions.size)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // --- Header ---
        QuizHeader(
            questionNumber = uiState.currentQuestionIndex + 1,
            totalQuestions = questions.size,
            timeLeftInSeconds = uiState.timeLeftInSeconds,
            showTimer = timeLimitInSeconds > 0
        )

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            strokeCap = StrokeCap.Round
        )

        // --- Question Content ---
        LazyColumn(
            modifier = Modifier.weight(1f)
        ) {
            // Image
            item {
                currentQuestion.imageRes?.let {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(it)
                            .crossfade(true)
                            .build(),
                        contentDescription = "Question Image",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .padding(bottom = 16.dp)
                            .clip(RoundedCornerShape(12.dp)), // Rounded corners
                        contentScale = ContentScale.Fit,
                        placeholder = painterResource(id = R.drawable.ic_launcher_background),
                        error = painterResource(id = R.drawable.ic_launcher_background)
                    )
                }
            }

            // Text
            item {
                Text(
                    text = currentQuestion.text,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
                )
            }

            // Options
            items(currentQuestion.options.size) { index ->
                val option = currentQuestion.options[index]
                SelectableOption(
                    text = option,
                    isSelected = (index == uiState.selectedOptionIndex),
                    onClick = { viewModel.selectOption(index) }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        // --- Footer ---
        Button(
            onClick = { viewModel.nextQuestion() },
            enabled = (uiState.selectedOptionIndex != null),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .height(48.dp)
        ) {
            val buttonText = if (uiState.currentQuestionIndex == questions.size - 1) "Finish Quiz" else "Next"
            Text(buttonText, fontSize = 16.sp)
        }
    }
}

@Composable
fun QuizHeader(
    questionNumber: Int,
    totalQuestions: Int,
    timeLeftInSeconds: Int,
    showTimer: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Question $questionNumber of $totalQuestions",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (showTimer) {
            TimerChip(seconds = timeLeftInSeconds)
        }
    }
}

/**
 * A styled chip for the timer.
 */
@Composable
fun TimerChip(seconds: Int) {
    val minutes = seconds / 60
    val remainingSeconds = seconds % 60
    val timeString = "${minutes.toString().padStart(2, '0')}:${remainingSeconds.toString().padStart(2, '0')}"

    val chipColor = if (seconds <= 10) MaterialTheme.colorScheme.errorContainer
    else MaterialTheme.colorScheme.primaryContainer
    val contentColor = if (seconds <= 10) MaterialTheme.colorScheme.onErrorContainer
    else MaterialTheme.colorScheme.onPrimaryContainer

    Surface(
        shape = RoundedCornerShape(50), // Fully rounded corners
        color = chipColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.AddCircle,
                contentDescription = "Timer",
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = timeString,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * ### REDESIGNED Selectable Option
 * Uses an OutlinedCard for a cleaner selection state.
 */
@Composable
fun SelectableOption(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth() // This makes the entire card fill the width
            .selectable(
                selected = isSelected,
                onClick = onClick,
                role = Role.RadioButton
            ),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke( // <-- Use BorderStroke directly
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                // No fillMaxWidth() needed here. The padding is all we need.
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = null // Correct, as it's handled by the parent
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f) // <-- THIS IS THE FIX
            )
        }
    }
}

/**
 * ### REDESIGNED Result Screen
 * Adds an animated CircularProgressIndicator to show the score.
 */
@Composable
fun ResultScreen(
    score: Int,
    totalQuestions: Int,
    onRestartClicked: () -> Unit
) {
    val percentage = if (totalQuestions > 0) {
        (score.toFloat() / totalQuestions.toFloat())
    } else {
        0f
    }

    // Animation for the progress bar
    val animatedProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        animatedProgress.animateTo(
            targetValue = percentage,
            animationSpec = tween(durationMillis = 1000)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "Quiz Complete!",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(32.dp))

            // Animated Score Circle
            ScoreIndicator(
                percentage = animatedProgress.value,
                score = score,
                total = totalQuestions
            )

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = onRestartClicked,
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Back to Home", fontSize = 16.sp)
            }
        }
    }
}

/**
 * A new composable for the animated score circle on the ResultScreen.
 */
@Composable
fun ScoreIndicator(
    percentage: Float,
    score: Int,
    total: Int,
    radius: Dp = 80.dp,
    strokeWidth: Dp = 12.dp
) {
    val scoreColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Box(
        modifier = Modifier.size(radius * 2),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val diameter = size.minDimension - strokeWidth.toPx()
            val sweepAngle = percentage * 360f

            // Background track
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round),
                topLeft = Offset(strokeWidth.toPx() / 2, strokeWidth.toPx() / 2),
                size = Size(diameter, diameter)
            )

            // Foreground progress
            drawArc(
                color = scoreColor,
                startAngle = -90f,
                sweepAngle = sweepAngle,
                useCenter = false,
                style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round),
                topLeft = Offset(strokeWidth.toPx() / 2, strokeWidth.toPx() / 2),
                size = Size(diameter, diameter)
            )
        }

        // Text in the center
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${(percentage * 100).toInt()}%",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = scoreColor
            )
            Text(
                text = "$score / $total",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}