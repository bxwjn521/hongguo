// SPDX-License-Identifier: GPL-3.0-only
const { createApp, ref, computed, onMounted, onUnmounted, nextTick, watch } = Vue;

// 自动识别 macOS / Windows / Linux 宿主平台并注入 root class
const isMac = /Mac|iPhone|iPad|iPod/i.test(navigator.userAgent) || (navigator.userAgentData && navigator.userAgentData.platform === 'macOS');
const isDesktop = /Electron\//.test(navigator.userAgent);
document.documentElement.classList.add(isDesktop ? (isMac ? 'platform-mac' : /Windows/i.test(navigator.userAgent) ? 'platform-win' : 'platform-linux') : 'platform-browser');

// 本机设备串码：本地随机生成一次后持久化在当前客户端（浏览器 localStorage + Cookie 兜底；APP WebView 同样适用）
const DEVICE_ID_STORAGE_KEY = 'hongguo_device_id';
let cachedDeviceId = '';
function generateLocalDeviceId() {
  let hex = '';
  try {
    if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function') {
      const bytes = new Uint8Array(10);
      crypto.getRandomValues(bytes);
      hex = [...bytes].map(b => b.toString(16).padStart(2, '0')).join('');
    }
  } catch {}
  if (!hex) {
    for (let i = 0; i < 20; i += 1) hex += Math.floor(Math.random() * 16).toString(16);
  }
  hex = hex.toUpperCase();
  return `HG-${hex.slice(0, 4)}-${hex.slice(4, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}`;
}
function readDeviceIdCookie() {
  try {
    if (typeof document === 'undefined' || !document.cookie) return '';
    const match = /(?:^|;\s*)hongguo_device_id=([^;]+)/.exec(document.cookie);
    return match ? decodeURIComponent(match[1]) : '';
  } catch { return ''; }
}
function writeDeviceIdCookie(id) {
  try {
    if (typeof document === 'undefined') return;
    const secure = typeof location !== 'undefined' && location.protocol === 'https:' ? '; Secure' : '';
    document.cookie = `hongguo_device_id=${encodeURIComponent(id)}; Max-Age=315360000; Path=/; SameSite=Lax${secure}`;
  } catch {}
}
function getOrCreateDeviceId() {
  if (cachedDeviceId) return cachedDeviceId;
  const valid = /^[A-Za-z0-9_-]{8,64}$/;
  let id = '';
  try { id = typeof localStorage !== 'undefined' ? (localStorage.getItem(DEVICE_ID_STORAGE_KEY) || '') : ''; } catch {}
  if (!valid.test(id)) id = readDeviceIdCookie();
  if (!valid.test(id)) id = generateLocalDeviceId();
  cachedDeviceId = id;
  try { if (typeof localStorage !== 'undefined') localStorage.setItem(DEVICE_ID_STORAGE_KEY, id); } catch {}
  writeDeviceIdCookie(id);
  return id;
}

// 自动播放流：本地记录已划过的短剧，3 天后过期失效（只保存在当前客户端，不写入 NAS）
const SWIPED_SERIES_STORAGE_KEY = 'hongguo_swiped_series_v1';
const SWIPED_SERIES_TTL_MS = 3 * 24 * 60 * 60 * 1000;
const AUTO_FLOW_TABS = ['ai-drama', 'real-drama', 'recommend'];
const MULTI_FILTER_TYPES = new Set(['category_dim_role', 'category_dim_epoch', 'category_dim_art_style']);
const HOME_FLOW_PREFETCH_UPCOMING = 3; // 首页预加载：当前部 + 后面最多 3 部
let swipedSeriesMemory = {};
function writeSwipedSeriesMap(map) {
  swipedSeriesMemory = { ...map };
  try {
    if (typeof localStorage !== 'undefined') localStorage.setItem(SWIPED_SERIES_STORAGE_KEY, JSON.stringify(map));
  } catch {}
}
function readSwipedSeriesMap() {
  let source = swipedSeriesMemory;
  try {
    const raw = typeof localStorage !== 'undefined' ? localStorage.getItem(SWIPED_SERIES_STORAGE_KEY) : null;
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) source = parsed;
    }
  } catch {}
  const now = Date.now();
  const cleaned = {};
  let changed = false;
  for (const [id, expireAt] of Object.entries(source || {})) {
    const expire = Number(expireAt);
    if (!id || !Number.isFinite(expire) || expire <= now) { changed = true; continue; }
    cleaned[id] = expire;
  }
  if (changed) writeSwipedSeriesMap(cleaned);
  return cleaned;
}
function isSeriesSwiped(seriesId) {
  const id = String(seriesId || '');
  if (!id) return false;
  const map = readSwipedSeriesMap();
  return Number(map[id]) > Date.now();
}
function markSeriesSwiped(seriesId) {
  const id = String(seriesId || '');
  if (!id) return;
  const map = readSwipedSeriesMap();
  map[id] = Date.now() + SWIPED_SERIES_TTL_MS;
  writeSwipedSeriesMap(map);
}

const app = createApp({
  setup() {
    // 视图模式与导航状态
    const viewMode = ref('catalog'); // 'catalog' | 'theater'
    const currentTab = ref('recommend'); // 'recommend' | 'real-drama' | 'ai-drama' | 'favorites' | 'history' | 'search'
    const searchKeyword = ref('');
    const searchHistory = ref([]);
    const showSearchHistory = ref(false);
    const showSearchInput = ref(false);
    let searchHistoryRevision = 0;
    let searchHistoryQueue = Promise.resolve();
    const hotTags = ref(['离婚', '战神', '重生', '逆袭', '神医', '千金', '豪门', '甜宠']);

    // 目录与短剧列表
    const currentDramas = ref([]);
    const currentPage = ref(1);
    const POSTER_BATCH_SIZE = 18; // 海报墙每次展示/加载 18 项
    const loadingMoreCatalog = ref(false);
    const catalogSentinel = ref(null);
    let posterVisibleCount = 0;
    let catalogBuffer = [];
    let catalogServerPage = 0;
    let catalogServerHasMore = false;
    const loadingCatalog = ref(false);
    const catalogError = ref(null);
    const hasMore = ref(false);
    const mineRefreshing = ref(false);
    const reservationOnlineRefreshing = ref(false);
    // 预约列表缓存：进入预约标签时先展示缓存，不再每次切换自动重新拉取；刷新需手动触发
    const reservationListCache = new Map();
    const showBackToTop = ref(false);
    const BACK_TO_TOP_AFTER_COUNT = 20;
    let catalogRequest = 0;
    let filterDefaultsReload = false;
    let submittedKeyword = '';

    // 官方榜单页状态
    const rankingMeta = ref({ groups: [] });
    const rankingMetaLoading = ref(false);
    const rankingMetaError = ref('');
    const rankingGroup = ref('');
    const rankingBoard = ref('');
    const rankingGender = ref('');
    // 官方筛选页状态
    const filterRows = ref([]);
    const filterSelections = ref({});

    // 自动播放流状态（仅 AI / 真人标签）：不展示海报墙，按当前列表自动播放并跳过 3 天内划过的短剧
    const isAutoFlowTab = computed(() => AUTO_FLOW_TABS.includes(currentTab.value));
    const isMineTab = computed(() => ['history', 'reservations', 'favorites'].includes(currentTab.value));
    const rankingGroups = computed(() => Array.isArray(rankingMeta.value?.groups) ? rankingMeta.value.groups : []);
    const currentRankingGroup = computed(() => rankingGroups.value.find(group => group.id === rankingGroup.value) || rankingGroups.value[0] || null);
    const currentRankingBoards = computed(() => currentRankingGroup.value?.boards || []);
    const currentRankingBoard = computed(() => currentRankingBoards.value.find(board => board.id === rankingBoard.value) || currentRankingBoards.value[0] || null);
    const rankingGenderOptions = computed(() => currentRankingBoard.value?.genders || []);
    const isCharacterRanking = computed(() => currentTab.value === 'rankings' && (
      rankingGroup.value === 'character' ||
      rankingBoard.value === 'character'
    ));
    const isActorRanking = computed(() => currentTab.value === 'rankings' && (
      isCharacterRanking.value ||
      rankingGroup.value === 'ranklist_celebrity' ||
      rankingBoard.value === 'ranklist_series_actor' ||
      rankingBoard.value === 'ranklist_actor_fans'
    ));
    const autoFlowActive = ref(false);
    const flowBootLoading = ref(false);
    const flowBootError = ref('');
    const flowExhausted = ref(false);
    const flowDetailOpen = ref(false);
    const flowSwitching = ref(false);
    const introExpanded = ref(false);
    const flowImmersive = computed(() => autoFlowActive.value && !flowDetailOpen.value && AUTO_FLOW_TABS.includes(currentTab.value));
    let flowGeneration = 0;
    let flowTab = '';
    let flowPending = [];
    let flowHistory = [];
    let flowHistoryIndex = -1;
    let flowSeenIds = new Set();
    let flowNextPage = 1;
    let flowHasMore = true;
    let flowAllowSwiped = false;
    let flowSwitchInFlight = false;
    let flowTouchStart = null;
    let flowWheelLockUntil = 0;
    let verticalNavLastAt = 0;
    const flowStepQueue = [];
    let flowDrainPromise = null;
    let nextSeasonResolveSeq = 0;
    const seriesDetailPrefetch = new Map();
    const seriesDetailPrefetching = new Map();
    let homePrefetchSeq = 0;
    let homePrefetchActive = false;
    const homeEpisodeBlobUrls = new Map();
    const homeEpisodeBlobLoading = new Set();
    let homeBlobPrefetchSeq = 0;
    let homeBlobAbort = null;
    let homeUpcomingFirstVids = [];
    let homeBlobStartedKey = '';

    // 剧星榜（演员排行榜）状态
    const actors = ref([]);
    const actorPage = ref(1);
    const actorGender = ref('all'); // 'all' | 'male' | 'female'
    const actorHasMore = ref(false);
    const actorRankDate = ref('');
    const loadingActors = ref(false);
    const activeActor = ref(null);
    const activeActorDetail = ref(null);
    const actorWorks = ref([]);
    const actorWorksOffset = ref(0);
    const actorWorksTotal = ref(0);
    const actorWorksHasMore = ref(false);
    const loadingActorWorks = ref(false);
    const loadingMoreWorks = ref(false);
    const actorWorksError = ref('');
    let currentActorRequestId = 0;
    let actorRankingRequestId = 0;

    // 剧场模式与播放器
    const videoEl = ref(null);
    const activeSeries = ref(null);
    const activeEpisodes = ref([]);
    const activeEpisodeIndex = ref(1);
    const isFavorited = ref(false);
    const isLiked = ref(false);
    const likeBusy = ref(false);
    const likeCount = ref(0);
    const favoriteCount = ref(0);
    let likeTouched = false;
    let favoriteTouched = false;
    const isPlaying = ref(false);
    const isBuffering = ref(false);
    const loadingSeries = ref(false);
    let lastRequestedDrama = null;
    // 本次剧场播放的来源队列：推荐列表回落 / 固定结果列表
    let theaterQueue = null;
    const recommendQueueState = { items: [], seen: new Set(), nextPage: 1, hasMore: true, loading: null };
    const videoErrorMessage = ref('');
    const currentTime = ref(0);
    const duration = ref(0);
    const bufferedPercent = ref(0);
    const playbackRate = ref('1.0');
    const showSpeedMenu = ref(false);
    function selectSpeed(rate) {
      playbackRate.value = rate;
      savePreferences({ playbackRate: rate });
      showSpeedMenu.value = false;
      changeSpeed();
    }
    const qualityOptions = [
      { value: 'auto', label: '自动' },
      { value: '1080p', label: '1080p' },
      { value: '720p', label: '720p' },
      { value: '540p', label: '540p' },
      { value: '360p', label: '360p' },
    ];
    const videoQuality = ref('auto');
    const showQualityMenu = ref(false);
    const volume = ref(1.0);
    const isMuted = ref(false);
    const showVolumeSlider = ref(false);
    let volumeSaveTimer = null;
    let volumeBeforeMute = null;
    const VOLUME_POPUP_AUTO_HIDE_MS = 5000;
    let volumePopupHideTimer = null;
    function clearVolumePopupHideTimer() {
      if (volumePopupHideTimer) {
        clearTimeout(volumePopupHideTimer);
        volumePopupHideTimer = null;
      }
    }
    function armVolumePopupHideTimer() {
      clearVolumePopupHideTimer();
      volumePopupHideTimer = setTimeout(() => {
        volumePopupHideTimer = null;
        showVolumeSlider.value = false;
      }, VOLUME_POPUP_AUTO_HIDE_MS);
    }
    function closeVolumePopup() {
      clearVolumePopupHideTimer();
      showVolumeSlider.value = false;
    }
    function handleVolumePopupEnter() {
      clearVolumePopupHideTimer();
    }
    function handleVolumePopupLeave() {
      if (showVolumeSlider.value) armVolumePopupHideTimer();
    }
    function toggleVolumeSlider() {
      if (showVolumeSlider.value) {
        closeVolumePopup();
        return;
      }
      showVolumeSlider.value = true;
      armVolumePopupHideTimer();
    }
    function adjustVolumeFromWheel(deltaY) {
      // 鼠标滚轮每格调节 1%
      const step = 0.01;
      const current = Math.max(0, Math.min(1, Number(volume.value) || 0));
      const next = Math.max(0, Math.min(1, Math.round((current + (deltaY < 0 ? step : -step)) * 100) / 100));
      if (next === current) return;
      volume.value = next;
      isMuted.value = next === 0;
      if (!isMuted.value) volumeBeforeMute = null;
      if (videoEl.value) {
        videoEl.value.volume = next;
        videoEl.value.muted = isMuted.value;
      }
      showOSD(`音量 ${Math.round(next * 100)}%`);
      if (volumeSaveTimer) clearTimeout(volumeSaveTimer);
      volumeSaveTimer = setTimeout(() => {
        volumeSaveTimer = null;
        savePreferences({ volume: next, isMuted: isMuted.value });
      }, 300);
    }
    const videoResolution = ref({ width: 0, height: 0 });

    const resolutionText = computed(() => {
      const w = videoResolution.value.width;
      const h = videoResolution.value.height;
      if (!w || !h) return '';
      const minDim = Math.min(w, h);
      if (minDim >= 2160) return '4K';
      if (minDim >= 1440) return '2K';
      if (minDim >= 1080) return '1080p';
      if (minDim >= 720) return '720p';
      if (minDim >= 540) return '540p';
      if (minDim >= 480) return '480p';
      if (minDim >= 360) return '360p';
      return `${minDim}p`;
    });

    const resolutionTitle = computed(() => {
      const w = videoResolution.value.width;
      const h = videoResolution.value.height;
      const selected = videoQuality.value === 'auto' ? '自动' : videoQuality.value;
      if (!w || !h) return `清晰度：${selected}（点击切换）`;
      return `当前视频分辨率：${w} × ${h} (${resolutionText.value}) · 已选清晰度：${selected}（点击切换）`;
    });
    const qualityButtonText = computed(() => {
      if (resolutionText.value) return resolutionText.value;
      return videoQuality.value === 'auto' ? '自动' : videoQuality.value;
    });

    function buildMediaQuery() {
      const params = [];
      if (!hevcSupported.value) params.push('hevc=0');
      if (videoQuality.value !== 'auto') params.push(`quality=${encodeURIComponent(videoQuality.value)}`);
      return params.length ? `?${params.join('&')}` : '';
    }

    function selectQuality(quality) {
      showQualityMenu.value = false;
      const next = qualityOptions.some(option => option.value === quality) ? quality : 'auto';
      if (videoQuality.value === next) return;
      videoQuality.value = next;
      savePreferences({ videoQuality: next });
      if (viewMode.value !== 'theater' || flowImmersive.value) return;
      const video = videoEl.value;
      const resumeSec = Number(video?.currentTime) || Number(currentTime.value) || 0;
      if (resumeSec > 0) pendingResumeSec = resumeSec;
      videoResolution.value = { width: 0, height: 0 };
      prefetchedMediaVids.clear();
      revokeHomeEpisodeBlobs();
      bytevc2Session?.stop();
      bytevc2Session = null;
      bytevc2Fallback = null;
      bytevc2FallbackActive = false;
      videoErrorMessage.value = '';
      lastSeekTarget = null;
      isBuffering.value = true;
      resetStallWatchdog();
      // 递增刷新计数，强制 <video :key> 重建并重新拉取所选清晰度
      streamRefreshTick.value += 1;
      notify(`清晰度已切换为 ${next === 'auto' ? '自动' : next}`);
      nextTick(() => {
        const nextVideo = videoEl.value;
        if (!nextVideo) return;
        try { nextVideo.load?.(); } catch (_) {}
        attemptAutoplay(nextVideo);
      });
    }
    const watchedMap = ref(new Map()); // seriesId -> Set(epIndexes)
    let progressTimer = null;
    let stallCheckTimer = null;
    let pendingResumeSec = 0;
    let progressReady = false;
    let lastNearEndPrefetch = 0;
    let prefetchedMediaVid = '';
    let progressSavePending = false;
    const comments = ref([]);
    const commentsTotal = ref(0);
    const commentsCursor = ref('');
    const commentsHasMore = ref(false);
    const commentsLoading = ref(false);
    const commentsError = ref('');
    const commentsLoaded = ref(false);
    const commentText = ref('');
    const commentSending = ref(false);
    const replyTarget = ref(null);
    const replyStates = ref({});
    let commentsKey = '';
    // 播放停滞自动重试：记录最后一次播放进度推进的时刻与已重试次数。
    const STALL_TIMEOUT_MS = 8000;
    const STALL_MAX_RETRIES = 2;
    let lastProgressAt = 0;
    let lastProgressSec = 0;
    let lastBufferedEnd = 0;
    let stallRetries = 0;
    let stallNotified = false;
    // 首帧加载停滞自动重试：元数据到达前 duration 仍为 0，基于播放进度的看门狗不适用。
    const INITIAL_LOAD_TIMEOUT_MS = 8000;
    const INITIAL_LOAD_MAX_RETRIES = 2;
    let initialLoadStartedAt = 0;
    let initialLoadRetries = 0;
    let initialLoadNotified = false;
    // CDN 302 自动刷新：与停滞重试相互独立，仅在片源探测明确报 CDN_REDIRECT 时使用。
    const CDN_REDIRECT_MAX_RETRIES = 1;
    let cdnRedirectRetries = 0;
    // 连续快退/快进时以最近一次主动 seek 目标为基准，避免 media 元素尚未完成 seek 时重复定位到同一点。
    let lastSeekTarget = null;
    let lastSeekAt = 0;
    let theaterRequest = 0;
    let characterSearchReturn = null;
    let searchReturnState = null;
    let activeOnlineReservationId = '';
    let activeOnlineReservationItemId = '';
    const autoCancelledReservations = new Set();
    let catalogScrollTop = 0;
    let fullscreenExitAt = 0;
    const toastText = ref('');
    const osdMessage = ref('');
    // 切集时在画面上方中间短暂显示当前集数（如 80/100），连播隐藏控件时用户仍能看到进度。
    const episodeOsd = ref('');
    let toastTimer, osdTimer, episodeOsdTimer;
    const sidebarOpen = ref(true);
    const isScrubbing = ref(false);
    const isFullscreen = ref(false);
    const isControlsHidden = ref(false);
    let controlsHideTimer = null;
    // 自动连播切集状态锁：切集后保持控件隐藏，直到用户真实交互才解除。
    // 用布尔锁而非固定时间窗口——短剧切集需解密加载，新 video 的 play 事件可能迟到数秒；
    // 时间窗口会在 play 到达前过期导致控件弹出，状态锁则与加载耗时无关。
    let autoAdvanceControlsLocked = false;
    // 鼠标位置基线：首次收到有效坐标只建立基线，不视为用户位移，
    // 避免切集时合成事件（坐标为 0,0 或与上次相同）被误判为真实移动而提前解锁。
    let lastMouseX = -1;
    let lastMouseY = -1;
    const previewTime = ref(0);
    const previewPercent = ref(0);
    const showPreview = ref(false);
    const showDramaDetailModal = ref(false);
    const relatedSeasons = ref([]);
    const reservedSeriesIds = ref(new Set());
    const reservationBusyId = ref('');
    const upcomingNextSeason = ref(null);
    const upcomingNextError = ref('');
    let upcomingNextContinueOptions = null;
    let upcomingNextWasPlaying = false;
    let upcomingLayerNavLockUntil = 0;
    const favoriteBusyId = ref('');
    const historyBusyId = ref('');
    const reservationOnline = ref(true); // true=已上线（默认），false=未上线
    const isCheckingSeasons = ref(false);
    const seriesBaseTitle = ref('');
    const showSeasonsModal = ref(false);
    const sidebarTab = ref('episodes'); // 'episodes' | 'comments' | 'seasons'
    const sidebarIntroExpanded = ref(false);
    function toggleSidebarIntro() {
      sidebarIntroExpanded.value = !sidebarIntroExpanded.value;
    }
    const randomMode = ref(false);
    const randomLoading = ref(false);
    const prefetchNext = ref(2);
    const prefetchedMediaVids = new Set();
    const danmakuInput = ref('');
    const danmakuSending = ref(false);
    const titleCopied = ref(false);
    let titleCopiedTimer = null;
    const seasonsCache = new Map();
    let currentSeasonsRequest = 0;
    const showAppMenu = ref(false);
    const currentDeviceId = ref('');
    const isResettingDevice = ref(false);
    const danmakuEnabled = ref(true);
    const showClock = ref(true);
    const showNetSpeed = ref(true);
    const showHomeIntro = ref(true);
    const showHomeEpisodeInfo = ref(true);
    const showAccount = ref(true);
    const clockText = ref('');
    const netSpeedBps = ref(0);
    let clockTimer = null;
    let netSpeedTimer = null;
    const showDanmakuSettings = ref(false);
    const danmakuLayer = ref(null);
    let danmakuEngine = null;
    let danmakuResizeObserver = null;
    function stopDanmakuAnimation() {
      danmakuResizeObserver?.disconnect();
      danmakuResizeObserver = null;
      danmakuEngine?.destroy();
      danmakuEngine = null;
    }

    // 根据文本长度和点赞标识预估弹幕的物理渲染像素宽度
    function estimateDanmakuWidth(text, likes = 0, fontScale = 1) {
      let width = 12; // 基础边距
      const str = String(text || '');
      for (let i = 0; i < str.length; i++) {
        const code = str.charCodeAt(i);
        // ASCII 半角字符约 10px，全角/中文约 20px (对应 font-size: 20px)
        width += (code >= 0x20 && code <= 0x7e) ? 10 : 20;
      }
      if (likes > 0) {
        const likeStr = '+' + likes;
        width += 6 + likeStr.length * 8;
      }
      const scale = Number.isFinite(fontScale) && fontScale > 0 ? fontScale : 1;
      return width * scale;
    }

    // 计算两相邻弹幕在同一轨道上不发生碰撞（间距 >= 8px）所需的最小时间差（秒）
    function calculateRequiredGap(wPrev, wNext, screenWidth, duration) {
      const gapPrev = duration * (wPrev + 8) / (screenWidth + wPrev);
      const gapNext = duration * (wNext + 8) / (screenWidth + wNext);
      return Math.max(gapPrev, gapNext);
    }

    // 基于真实物理时空长度与多轨道连续调度的弹幕“高赞优先”优选算法
    function prioritizeDanmakuItems(items, options = {}) {
      if (!Array.isArray(items) || !items.length) return [];
      const likesPriority = options.likesPriority !== false;
      if (!likesPriority) return [...items];

      const rows = Math.max(1, Number(options.rows) || 3);
      const screenWidth = Math.max(320, Number(options.screenWidth) || 800);
      const duration = Math.min(60, Math.max(3, Number(options.speedSeconds) || 16));
      const fontScale = Math.min(2.4, Math.max(0.6, (Number(options.fontSize) || 20) / 20));

      // 提取并预估每条弹幕的物理属性
      const candidates = items.map((item, index) => {
        const likes = Number.isSafeInteger(item.likes) && item.likes > 0 ? item.likes : 0;
        const time = Number(item.time) || 0;
        const width = estimateDanmakuWidth(item.text, likes, fontScale);
        return {
          raw: item,
          time,
          likes,
          width,
          index
        };
      });

      // 严格按时间先后排序；同时间点按点赞数降序优先
      candidates.sort((a, b) => {
        if (a.time !== b.time) return a.time - b.time;
        if (b.likes !== a.likes) return b.likes - a.likes;
        return a.index - b.index;
      });

      // 初始化每一条轨道的排期列表
      const tracks = Array.from({ length: rows }, () => ({ items: [] }));

      for (const c of candidates) {
        let freeTrackIndex = -1;
        let minGapToLast = Infinity;

        // 1. 查找是否存在无需发生阻挡冲突即可容纳 c 的空闲轨道
        for (let k = 0; k < rows; k++) {
          const trackItems = tracks[k].items;
          if (trackItems.length === 0) {
            freeTrackIndex = k;
            break;
          }
          const prev = trackItems[trackItems.length - 1];
          const reqGap = calculateRequiredGap(prev.width, c.width, screenWidth, duration);
          if (c.time >= prev.time + reqGap) {
            const gap = c.time - (prev.time + reqGap);
            if (gap < minGapToLast) {
              minGapToLast = gap;
              freeTrackIndex = k;
            }
          }
        }

        if (freeTrackIndex !== -1) {
          tracks[freeTrackIndex].items.push(c);
          continue;
        }

        // 2. 所有轨道均处于阻挡期（发生同屏碰撞冲突！）
        // 若当前弹幕拥有更高的点赞数，则淘汰正在阻挡它的低赞/0赞弹幕
        if (c.likes > 0) {
          let bestReplaceTrack = -1;
          let minIncumbentLikes = c.likes; // 必须严格低于 c 的点赞数
          let maxRemainingBlock = -Infinity;

          for (let k = 0; k < rows; k++) {
            const trackItems = tracks[k].items;
            const incumbent = trackItems[trackItems.length - 1];
            if (incumbent.likes >= c.likes) continue; // 现有弹幕点赞数不低于 c，不能替代

            // 检查剔除现有弹幕后，c 与该轨道倒数第二条弹幕是否无冲突
            let canReplace = true;
            if (trackItems.length >= 2) {
              const prevBefore = trackItems[trackItems.length - 2];
              const reqGapWithPrev = calculateRequiredGap(prevBefore.width, c.width, screenWidth, duration);
              if (c.time < prevBefore.time + reqGapWithPrev) {
                canReplace = false;
              }
            }

            if (canReplace) {
              const reqGap = calculateRequiredGap(incumbent.width, c.width, screenWidth, duration);
              const remainingBlock = (incumbent.time + reqGap) - c.time;

              // 优选原则：优先淘汰点赞最低的；若同为 0 赞，淘汰阻挡时间最长的
              if (incumbent.likes < minIncumbentLikes ||
                  (incumbent.likes === minIncumbentLikes && remainingBlock > maxRemainingBlock)) {
                minIncumbentLikes = incumbent.likes;
                maxRemainingBlock = remainingBlock;
                bestReplaceTrack = k;
              }
            }
          }

          if (bestReplaceTrack !== -1) {
            // 舍弃并替换该轨道上的低赞/0赞弹幕，让高赞弹幕上屏
            tracks[bestReplaceTrack].items.pop();
            tracks[bestReplaceTrack].items.push(c);
          }
        }
      }

      // 收集所有成功上轨的弹幕并恢复严格的时间戳顺序
      const result = [];
      for (let k = 0; k < rows; k++) {
        for (const entry of tracks[k].items) {
          result.push(entry.raw);
        }
      }

      result.sort((a, b) => (Number(a.time) || 0) - (Number(b.time) || 0));
      return result;
    }

    function startDanmakuAnimation() {
      if (!danmakuEnabled.value || !videoEl.value || !danmakuLayer.value || typeof Danmaku === 'undefined') return;
      if (danmakuEngine) {
        if (videoEl.value && !videoEl.value.paused) {
          danmakuEngine.play?.();
        }
        return;
      }
      const layer = danmakuLayer.value;
      const prioritized = prioritizeDanmakuItems(danmakuItems.value, {
        rows: danmakuRows.value,
        speedSeconds: danmakuScrollSeconds.value,
        fontSize: danmakuFontSize.value,
        screenWidth: layer.offsetWidth || 800,
        likesPriority: danmakuLikesPriority.value
      });
      const comments = prioritized.map(item => ({
        time: item.time,
        likes: Number(item.likes) || 0,
        render() {
          const text = document.createElement('span');
          text.className = 'danmaku-item';
          text.style.color = danmakuColor(item);
          text.textContent = item.text;
          if (item.likes > 0) {
            const likes = document.createElement('sup');
            likes.className = 'danmaku-likes';
            likes.textContent = '+' + item.likes;
            text.appendChild(likes);
          }
          return text;
        }
      }));
      danmakuEngine = new Danmaku({ container: layer, media: videoEl.value, comments, speed: danmakuSpeedForWidth(layer.offsetWidth) });
      if (videoEl.value && !videoEl.value.paused) {
        danmakuEngine.seek?.();
        danmakuEngine.play?.();
      }
      const resize = () => {
        if (!danmakuEngine || !layer.offsetWidth || !layer.offsetHeight) return;
        danmakuEngine.speed = danmakuSpeedForWidth(layer.offsetWidth);
        danmakuEngine.resize();
      };
      if (typeof ResizeObserver !== 'undefined') {
        danmakuResizeObserver = new ResizeObserver(resize);
        danmakuResizeObserver.observe(layer);
      }
    }
    function refreshDanmakuEngine() {
      stopDanmakuAnimation();
      nextTick(startDanmakuAnimation);
    }
    function handleDanmakuHoverStart(e) {
      const target = e?.target;
      if (!target || typeof target.closest !== 'function' || !target.closest('.danmaku-item')) return;
      danmakuEngine?.setHoveredComment?.(target, true);
    }
    function handleDanmakuHoverEnd(e) {
      const target = e?.target;
      if (!target || typeof target.closest !== 'function' || !target.closest('.danmaku-item')) return;
      const related = e?.relatedTarget;
      if (related && typeof related.closest === 'function' && related.closest('.danmaku-item')) return;
      danmakuEngine?.setHoveredComment?.(target, false);
    }
    let officialDanmakuItems = [];
    let commentDanmakuSource = [];
    function commentTextToDanmakuText(text) {
      return parseCommentRichText(text).map(segment => segment.text).join('');
    }
    function buildCommentDanmakuItems(list, durationSec) {
      const candidates = (Array.isArray(list) ? list : [])
        .filter(item => item && String(item.content || '').trim())
        .map(item => ({ item, likes: Math.max(0, Number(item.likes) || 0) }));
      candidates.sort((a, b) => (b.likes - a.likes) || (Number(b.item.created_at) || 0) - (Number(a.item.created_at) || 0));
      const top = candidates.slice(0, 30);
      if (!top.length) return [];
      const span = Number(durationSec) > 0 ? Number(durationSec) : 120;
      const lastSlot = Math.max(0.5, span - 1);
      return top.map((entry, index) => {
        const ratio = top.length > 1 ? index / (top.length - 1) : 0;
        const time = Number((0.5 + ratio * Math.max(0, lastSlot - 0.5)).toFixed(3));
        return {
          time,
          text: commentTextToDanmakuText(entry.item.content),
          likes: entry.likes,
          color: '#ffffff',
          mode: 'rtl',
          source: 'comment',
        };
      });
    }
    function rebuildDanmakuPool() {
      const commentItems = buildCommentDanmakuItems(commentDanmakuSource, Number(duration.value) || 0);
      danmakuItems.value = [...officialDanmakuItems, ...commentItems];
      refreshDanmakuEngine();
    }
    const changedPreferences = new Set();
    const LOCAL_PREFS_KEY = 'hongguo_web_prefs_v1';
    function readLocalPreferences() {
      try {
        const parsed = JSON.parse(localStorage.getItem(LOCAL_PREFS_KEY) || '{}');
        return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : {};
      } catch (_) { return {}; }
    }
    function savePreferences(values) {
      Object.keys(values).forEach(key => changedPreferences.add(key));
      try {
        localStorage.setItem(LOCAL_PREFS_KEY, JSON.stringify({ ...readLocalPreferences(), ...values }));
      } catch (_) { notify('播放器设置保存失败'); }
    }
    async function loadPreferences() {
      try {
        const prefs = readLocalPreferences();
        const refs = { danmakuEnabled, danmakuRows, danmakuOpacity, volume, isMuted, playbackRate, videoQuality, fitMode, randomMode, showClock, showNetSpeed, showHomeIntro, showHomeEpisodeInfo, showAccount, danmakuFontSize, danmakuScrollSeconds };
        for (const [key, value] of Object.entries(prefs)) {
          if (refs[key] && !changedPreferences.has(key)) refs[key].value = value;
        }
        if (!changedPreferences.has('danmakuFontSize')) {
          const size = Number(prefs.danmakuFontSize);
          danmakuFontSize.value = Number.isFinite(size) && size >= 12 && size <= 48 ? Math.round(size) : 30;
        }
        if (!changedPreferences.has('danmakuScrollSeconds')) {
          const secs = Number(prefs.danmakuScrollSeconds);
          if (Number.isFinite(secs) && secs >= 3 && secs <= 60) danmakuScrollSeconds.value = Math.round(secs);
          else if (['fast', 'medium', 'slow'].includes(prefs.danmakuSpeed)) {
            danmakuScrollSeconds.value = prefs.danmakuSpeed === 'fast' ? 12 : prefs.danmakuSpeed === 'slow' ? 20 : 16;
          } else danmakuScrollSeconds.value = 16;
        }
        danmakuLikesPriority.value = true;
        if (!danmakuEnabled.value) stopDanmakuAnimation();
        if (videoEl.value) {
          videoEl.value.volume = Number(volume.value);
          videoEl.value.muted = isMuted.value;
          videoEl.value.playbackRate = Number(playbackRate.value);
        }
      } catch (_) { /* Keep defaults when stored preferences cannot be read. */ }
    }
    const danmakuScrollSeconds = ref(16);
    const danmakuFontSize = ref(30);
    const danmakuLineHeight = computed(() => Math.max(18, Math.round(danmakuFontSize.value * 1.45)));
    const danmakuLayerHeight = computed(() => danmakuRows.value * Math.max(32, danmakuLineHeight.value));
    function danmakuSpeedForWidth(width) {
      const secs = Math.min(60, Math.max(3, Number(danmakuScrollSeconds.value) || 16));
      return Math.max(1, width / secs);
    }
    function updateDanmakuScrollSeconds(value) {
      const next = Math.min(60, Math.max(3, Math.round(Number(value) || 16)));
      danmakuScrollSeconds.value = next;
      savePreferences({ danmakuScrollSeconds: next });
    }
    function syncDanmakuItemSizesAndResize() {
      try {
        if (danmakuEngine?.comments) {
          for (const cmt of danmakuEngine.comments) {
            if (!cmt.node) continue;
            const w = cmt.node.offsetWidth;
            const h = cmt.node.offsetHeight;
            if (w > 0) cmt.width = w;
            if (h > 0) cmt.height = h;
          }
        }
        danmakuEngine?.resize?.();
      } catch (_) {}
    }
    function updateDanmakuFontSize(value) {
      const next = Math.min(48, Math.max(12, Math.round(Number(value) || 30)));
      danmakuFontSize.value = next;
      savePreferences({ danmakuFontSize: next });
      nextTick(syncDanmakuItemSizesAndResize);
    }
    function updateDanmakuRows(value) {
      const next = Math.min(5, Math.max(1, Math.round(Number(value) || 3)));
      danmakuRows.value = next;
      savePreferences({ danmakuRows: next });
      nextTick(() => { try { danmakuEngine?.resize?.(); } catch (_) {} });
    }
    function updateDanmakuOpacityPercent(value) {
      const percent = Math.min(100, Math.max(1, Math.round(Number(value) || 80)));
      danmakuOpacity.value = percent / 100;
      savePreferences({ danmakuOpacity: danmakuOpacity.value });
    }
    // 弹幕设置按钮长按连续调整：按下立即生效，350ms 后每 100ms 重复一次。
    const DANMAKU_HOLD_DELAY_MS = 350;
    const DANMAKU_HOLD_INTERVAL_MS = 100;
    let danmakuHoldDelayTimer = null;
    let danmakuHoldIntervalTimer = null;
    function stopDanmakuHold() {
      if (danmakuHoldDelayTimer) { clearTimeout(danmakuHoldDelayTimer); danmakuHoldDelayTimer = null; }
      if (danmakuHoldIntervalTimer) { clearInterval(danmakuHoldIntervalTimer); danmakuHoldIntervalTimer = null; }
    }
    function startDanmakuHold(action) {
      stopDanmakuHold();
      if (typeof action !== 'function') return;
      action();
      danmakuHoldDelayTimer = setTimeout(() => {
        danmakuHoldDelayTimer = null;
        danmakuHoldIntervalTimer = setInterval(action, DANMAKU_HOLD_INTERVAL_MS);
      }, DANMAKU_HOLD_DELAY_MS);
    }
    function handleDanmakuStepClick(event, action) {
      // 指针单击/长按已在 pointerdown 中处理，这里只补充键盘触发的 click（detail 为 0）。
      if (event && Number(event.detail) > 0) return;
      if (typeof action === 'function') action();
    }
    watch(danmakuScrollSeconds, () => {
      if (danmakuEngine && danmakuLayer.value?.offsetWidth) danmakuEngine.speed = danmakuSpeedForWidth(danmakuLayer.value.offsetWidth);
    });
    const danmakuRows = ref(3);
    const danmakuLikesPriority = ref(true);
    const danmakuOpacity = ref(0.8);
    const danmakuOpacityPercent = computed(() => Math.min(100, Math.max(1, Math.round(Number(danmakuOpacity.value) * 100))));
    const danmakuItems = ref([]);
    const danmakuStatus = ref('');
    let danmakuKey = '';
    let danmakuRequest = 0;
    async function loadDanmaku(force = false) {
      const vid = activeEpisodes.value.find(e => e.vid_index === activeEpisodeIndex.value)?.vid;
      const seriesId = activeSeries.value?.series_id;
      const key = `${seriesId}:${vid}`;
      if (!danmakuEnabled.value || !vid || !seriesId || (!force && key === danmakuKey)) return;
      danmakuKey = key;
      const request = ++danmakuRequest;
      officialDanmakuItems = [];
      danmakuItems.value = [];
      refreshDanmakuEngine();
      danmakuStatus.value = '弹幕加载中';
      try {
        const response = await fetch(`/api/danmaku/${encodeURIComponent(seriesId)}/${encodeURIComponent(vid)}${force ? '?fresh=1' : ''}`);
        if (!response.ok) throw new Error('请求失败');
        const data = await response.json();
        if (request !== danmakuRequest) return;
        officialDanmakuItems = Array.isArray(data.items) ? data.items : [];
        rebuildDanmakuPool();
        danmakuStatus.value = data.notice || (data.success ? `弹幕 ${danmakuItems.value.length} 条` : '弹幕加载失败');
      } catch (_) {
        if (request === danmakuRequest) {
          danmakuStatus.value = '弹幕加载失败';
          if (commentDanmakuSource.length) rebuildDanmakuPool();
        }
      }
    }
    function toggleDanmaku() {
      danmakuEnabled.value = !danmakuEnabled.value;
      savePreferences({ danmakuEnabled: danmakuEnabled.value });
      if (danmakuEnabled.value) { loadDanmaku(true); nextTick(startDanmakuAnimation); }
      else { stopDanmakuAnimation(); danmakuRequest++; danmakuKey = ''; officialDanmakuItems = []; danmakuItems.value = []; }
    }
    function toggleDisplaySetting(key) {
      const map = { showClock, showNetSpeed, showHomeIntro, showHomeEpisodeInfo, showAccount };
      const target = map[key];
      if (!target) return;
      target.value = !target.value;
      savePreferences({ [key]: target.value });
      if (key === 'showNetSpeed' && !target.value) netSpeedBps.value = 0;
    }
    // 全剧统一点赞数档位，500 赞及以上使用最高热度颜色。
    function danmakuColor(item) {
      const likes = Number.isSafeInteger(item.likes) && item.likes > 0 ? item.likes : 0;
      if (likes >= 500) return '#ff7777';
      if (likes >= 100) return '#ffad72';
      if (likes >= 20) return '#ffd87a';
      if (likes >= 1) return '#a8dcff';
      return '#ffffff';
    }
    watch([danmakuLayer, videoEl, danmakuLikesPriority], refreshDanmakuEngine, { flush: 'post' });
    const showAboutModal = ref(false);
    const showDisclaimerModal = ref(false);
    const appVersion = ref('');
    // 右上角菜单：手工检查更新。仅在启动时与用户主动点击时调用，不做定时轮询。
    const updateState = ref('idle'); // idle / checking / latest / available / error
    const updateInfo = ref(null);
    const updateError = ref('');

    async function checkForUpdate() {
      if (updateState.value === 'checking') return;
      updateState.value = 'checking';
      updateError.value = '';
      try {
        const res = await fetch('/api/system/update-check');
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(typeof data?.error === 'string' ? data.error : '检查更新失败');
        updateInfo.value = data;
        updateState.value = data.hasUpdate ? 'available' : 'latest';
      } catch (error) {
        updateError.value = error.message || '检查更新失败，请稍后重试';
        updateState.value = 'error';
      }
    }

    const showSoftwareUpdateModal = ref(false);
    const softwareUpdateCheck = ref(null);
    const softwareUpdateStatus = ref(null);
    const softwareUpdateLoading = ref(false);
    const softwareUpdateBusy = ref(false);
    let softwareUpdatePollTimer = null;
    let softwareUpdatePollFails = 0;
    const softwareUpdateActive = computed(() => Boolean(softwareUpdateStatus.value?.active));
    function stopSoftwareUpdatePolling() {
      if (softwareUpdatePollTimer) { clearTimeout(softwareUpdatePollTimer); softwareUpdatePollTimer = null; }
    }
    function formatUpdateState(state) {
      const map = {
        checking: '正在准备更新...',
        downloading: '正在下载更新包...',
        verifying: '正在校验更新包...',
        extracting: '正在解压更新包...',
        installing: '正在安装更新...',
        restarting: '正在重启服务...',
        healthcheck: '正在等待服务就绪...',
        success: '更新成功',
        failed: '更新失败',
        idle: '空闲',
      };
      return map[state] || state || '空闲';
    }
    function formatUpdateSize(bytes) {
      const value = Math.max(0, Number(bytes) || 0);
      if (!value) return '-';
      if (value < 1024) return `${value} B`;
      if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`;
      return `${(value / 1024 / 1024).toFixed(2)} MB`;
    }
    function formatUpdateTime(value) {
      if (!value) return '-';
      const date = typeof value === 'number' ? new Date(value) : new Date(value);
      if (Number.isNaN(date.getTime())) return String(value);
      const pad = n => String(n).padStart(2, '0');
      return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
    }
    async function refreshSoftwareUpdate({ check = true } = {}) {
      if (softwareUpdateBusy.value) return;
      softwareUpdateBusy.value = true;
      if (check) softwareUpdateLoading.value = true;
      try {
        const statusRes = await fetch('/api/update/status', { cache: 'no-store' }).then(r => r.json());
        if (statusRes?.data) softwareUpdateStatus.value = statusRes.data;
        if (softwareUpdateStatus.value?.active) {
          startSoftwareUpdatePolling();
          return;
        }
        if (check) {
          const data = await fetch('/api/update/check', { cache: 'no-store' }).then(r => r.json());
          softwareUpdateCheck.value = data;
        }
      } catch (error) {
        softwareUpdateCheck.value = {
          ...(softwareUpdateCheck.value || {}),
          success: false,
          message: '检查更新失败：' + (error?.message || '网络异常'),
        };
      } finally {
        softwareUpdateLoading.value = false;
        softwareUpdateBusy.value = false;
      }
    }
    async function openSoftwareUpdateModal() {
      pausePlaybackForSettingsPopup();
      showAppMenu.value = false;
      showSoftwareUpdateModal.value = true;
      softwareUpdateCheck.value = null;
      softwareUpdateStatus.value = null;
      softwareUpdatePollFails = 0;
      stopSoftwareUpdatePolling();
      await refreshSoftwareUpdate({ check: true });
    }
    function closeSoftwareUpdateModal() {
      showSoftwareUpdateModal.value = false;
      stopSoftwareUpdatePolling();
      resumePlaybackAfterSettingsPopup();
    }
    async function startSoftwareUpdate() {
      if (softwareUpdateBusy.value || softwareUpdateActive.value) return;
      if (!softwareUpdateCheck.value?.has_update) return;
      softwareUpdateBusy.value = true;
      try {
        const res = await fetch('/api/update/start', { method: 'POST', cache: 'no-store' });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '启动更新失败');
        if (data?.data) softwareUpdateStatus.value = data.data;
        softwareUpdatePollFails = 0;
        startSoftwareUpdatePolling();
      } catch (error) {
        softwareUpdateCheck.value = {
          ...(softwareUpdateCheck.value || {}),
          success: false,
          message: '启动更新失败：' + (error?.message || '请稍后重试'),
        };
      } finally {
        softwareUpdateBusy.value = false;
      }
    }
    function startSoftwareUpdatePolling() {
      stopSoftwareUpdatePolling();
      const tick = async () => {
        softwareUpdatePollTimer = null;
        if (!showSoftwareUpdateModal.value) return;
        try {
          const res = await fetch('/api/update/status', { cache: 'no-store' });
          const data = await res.json().catch(() => ({}));
          if (!res.ok) throw new Error('status unavailable');
          softwareUpdatePollFails = 0;
          if (data?.data) softwareUpdateStatus.value = data.data;
          if (softwareUpdateStatus.value?.active) {
            softwareUpdatePollTimer = setTimeout(tick, 1000);
          } else if (softwareUpdateStatus.value?.state === 'success') {
            softwareUpdateCheck.value = null;
            refreshSoftwareUpdate({ check: true });
          }
        } catch {
          softwareUpdatePollFails += 1;
          if (softwareUpdatePollFails <= 120) {
            softwareUpdatePollTimer = setTimeout(tick, 1500);
          } else {
            softwareUpdateStatus.value = {
              ...(softwareUpdateStatus.value || {}),
              state: 'failed',
              active: false,
              error: '服务长时间未恢复，请刷新页面检查运行状态',
              message: '更新结果未确认',
            };
          }
        }
      };
      tick();
    }

    const showDownloadModal = ref(false);
    const downloadPlatform = ref('tv');
    const downloadTabs = [
      { id: 'tv', label: 'TV端' },
      { id: 'phone', label: '手机端' },
      { id: 'tablet', label: '平板端' },
    ];
    const downloadInfo = ref(null);
    const downloadLoading = ref(false);
    const downloadError = ref('');
    const activeDownload = computed(() => {
      const list = downloadInfo.value?.platforms;
      if (!Array.isArray(list) || !list.length) return null;
      return list.find(item => item.id === downloadPlatform.value) || list[0];
    });
    async function fetchDownloadInfo(force = false) {
      if (downloadLoading.value) return;
      downloadLoading.value = true;
      downloadError.value = '';
      try {
        const res = await fetch(`/api/system/downloads${force ? '?refresh=1' : ''}`, { cache: 'no-store' });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(typeof data?.error === 'string' ? data.error : '获取下载链接失败');
        downloadInfo.value = data;
        if (!Array.isArray(data.platforms) || !data.platforms.some(item => item.id === downloadPlatform.value)) {
          downloadPlatform.value = data.platforms?.[0]?.id || 'tv';
        }
      } catch (error) {
        downloadError.value = error.message || '获取下载链接失败，请稍后重试';
      } finally {
        downloadLoading.value = false;
      }
    }
    async function openDownloadModal() {
      pausePlaybackForSettingsPopup();
      showAppMenu.value = false;
      showDownloadModal.value = true;
      downloadError.value = '';
      await fetchDownloadInfo(false);
    }
    function refreshDownloadInfo() {
      fetchDownloadInfo(true);
    }
    function openDownloadLink(url) {
      const target = String(url || '').trim();
      if (!target) return;
      window.open(target, '_blank');
    }
    function closeDownloadModal() {
      showDownloadModal.value = false;
      resumePlaybackAfterSettingsPopup();
    }

    const sourcePackUpdateState = ref('idle');
    const sourcePackUpdateInfo = ref(null);
    const sourcePackUpdateError = ref('');
    const sourcePackUpdateMessage = ref('');
    async function checkSourcePackUpdate() {
      if (sourcePackUpdateState.value === 'checking') return;
      sourcePackUpdateState.value = 'checking';
      sourcePackUpdateError.value = '';
      sourcePackUpdateMessage.value = '';
      try {
        const res = await fetch('/api/source-pack/check', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ force: true }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '接口更新失败');
        sourcePackUpdateInfo.value = data;
        if (data.error) {
          sourcePackUpdateState.value = 'error';
          sourcePackUpdateError.value = data.error;
        } else {
          sourcePackUpdateState.value = 'done';
          sourcePackUpdateMessage.value = data.updated
            ? '接口已更新到最新版本'
            : data.upToDate
              ? '当前已是最新接口'
              : '接口检查完成';
        }
      } catch (error) {
        sourcePackUpdateState.value = 'error';
        sourcePackUpdateError.value = error.message || '接口更新失败，请稍后重试';
      }
    }

    const showShortcutsModal = ref(false);

    // ================= 红果账号登录（方案 A：客户端本地缓存不透明 token） =================
    const ACCOUNT_TOKEN_KEY = 'hongguo_account_token';
    const account = ref(null);
    const accountToken = ref('');
    const showAccountModal = ref(false);
    const showDeviceModal = ref(false);
    const viewers = ref([]);
    const viewersLoading = ref(false);
    const VIEWER_NAMES_KEY = 'hongguo_web_viewer_names_v1';
    function readViewerNames() {
      try {
        const parsed = JSON.parse(localStorage.getItem(VIEWER_NAMES_KEY) || '{}');
        return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : {};
      } catch (_) { return {}; }
    }
    const viewerNames = ref(readViewerNames());
    function viewerDisplayName(v) {
      const id = String(v?.device_id || '');
      const custom = id ? viewerNames.value[id] : '';
      return (custom && String(custom).trim()) || v?.device_name || v?.platform || '未知设备';
    }
    function viewerPlatformLabel(platform) {
      const key = String(platform || '').trim().toLowerCase();
      if (key === 'phone') return '手机端';
      if (key === 'tablet') return '平板端';
      if (key === 'android' || key === 'tv') return 'TV端';
      if (key === 'web') return '网页端';
      return platform || '未知端';
    }
    function viewerShowTraffic(v) {
      const key = String(v?.platform || '').trim().toLowerCase();
      return key !== 'phone' && key !== 'tablet';
    }
    const sortedViewers = computed(() => [...viewers.value].sort((a, b) => {
      const byName = viewerDisplayName(a).localeCompare(viewerDisplayName(b), 'zh-Hans-CN', { numeric: true, sensitivity: 'base' });
      if (byName !== 0) return byName;
      return String(a.device_id || '').localeCompare(String(b.device_id || ''));
    }));
    function startEditViewerName(v) {
      if (!v?.device_id) return;
      editingSessionId.value = String(v.device_id);
      editingSessionName.value = viewerNames.value[String(v.device_id)] || v.device_name || '';
      nextTick(() => {
        try { document.querySelector('.account-session-name-input')?.focus?.(); } catch {}
      });
    }
    function saveViewerName(v) {
      const id = String(v?.device_id || '');
      if (!id) return;
      const name = String(editingSessionName.value || '').trim().slice(0, 40);
      const next = { ...viewerNames.value };
      if (name) next[id] = name;
      else delete next[id];
      viewerNames.value = next;
      try { localStorage.setItem(VIEWER_NAMES_KEY, JSON.stringify(next)); } catch {}
      editingSessionId.value = '';
      editingSessionName.value = '';
      notify(name ? '已保存设备名称' : '已恢复默认名称');
    }
    function cancelEditViewerName() {
      editingSessionId.value = '';
      editingSessionName.value = '';
    }
    const accountTab = ref('qr');
    const accountBusy = ref(false);
    const accountError = ref('');
    const deviceId = ref(getOrCreateDeviceId());
    const accountSessions = ref([]);
    const accountSessionsLoading = ref(false);
    const editingSessionId = ref('');
    const editingSessionName = ref('');
    const sessionRenameBusy = ref(false);
    const trafficResetBusyId = ref('');
    let accountSessionsPollTimer = null;
    let presenceTimer = null;
    let pendingReservationCancelTimer = null;
    const deviceCopied = ref(false);
    const qrLoading = ref(false);
    const qrImage = ref('');
    const qrLoginId = ref('');
    const qrStatus = ref('');
    const smsRegions = ref([
      { code: '86', name: '中国大陆' }, { code: '852', name: '中国香港' }, { code: '853', name: '中国澳门' },
      { code: '886', name: '中国台湾' }, { code: '60', name: '马来西亚' }, { code: '65', name: '新加坡' },
      { code: '62', name: '印度尼西亚' }, { code: '63', name: '菲律宾' }, { code: '84', name: '越南' },
      { code: '81', name: '日本' }, { code: '82', name: '韩国' }
    ]);
    const smsRegionCode = ref('86');
    const smsPhone = ref('');
    const smsCode = ref('');
    const smsLoginId = ref('');
    const smsSending = ref(false);
    const smsLoggingIn = ref(false);
    const smsRetryAfter = ref(0);
    const smsVerification = ref(null);
    const smsVerifyStatus = ref('');
    let qrPollTimer = null;
    let smsCountdownTimer = null;
    let smsVerifyTimer = null;
    let qrPollFailures = 0;

    // 登录态由服务端写入 HttpOnly Cookie（按域名共享、不按端口隔离）。
    // localStorage 仅用于兼容旧版本遗留的 token，迁移到 Cookie 后立即清除。
    function readLegacyStoredAccountToken() {
      try { return typeof localStorage !== 'undefined' ? (localStorage.getItem(ACCOUNT_TOKEN_KEY) || '') : ''; } catch { return ''; }
    }
    function clearLegacyStoredAccountToken() {
      try {
        if (typeof localStorage !== 'undefined') localStorage.removeItem(ACCOUNT_TOKEN_KEY);
      } catch {}
    }
    function deviceHeaders(extra = {}) {
      const platform = (typeof navigator !== 'undefined' && (navigator.userAgentData?.platform || navigator.platform)) || 'Web';
      return {
        'X-Device-Id': deviceId.value,
        'X-Client-Type': 'web',
        'X-Device-Name': encodeURIComponent(`浏览器 ${platform}`.trim()),
        ...extra,
      };
    }
    function accountAuthHeaders(extra = {}) {
      const token = accountToken.value;
      return { ...deviceHeaders(extra), ...(token ? { Authorization: `Bearer ${token}` } : {}) };
    }

    let accountFavoritesCache = { key: '', at: 0, items: null };
    let accountFavoritesPrompt = null;

    function currentAccountFavoritesKey() {
      return account.value ? String(account.value.id || account.value.nickname || '') : '';
    }

    function invalidateAccountFavoritesCache() {
      accountFavoritesCache = { key: '', at: 0, items: null };
      accountFavoritesPrompt = null;
    }

    async function loadAccountFavorites({ force = false } = {}) {
      const key = currentAccountFavoritesKey();
      if (!key) return [];
      if (!force && accountFavoritesCache.key === key && Array.isArray(accountFavoritesCache.items) && Date.now() - accountFavoritesCache.at < 60000) {
        return accountFavoritesCache.items;
      }
      if (!force && accountFavoritesPrompt && accountFavoritesPrompt.key === key) return accountFavoritesPrompt.promise;
      const prompt = { key, promise: null };
      prompt.promise = fetch('/api/account/favorites', { headers: accountAuthHeaders(), cache: 'no-store' })
        .then(async res => {
          const data = await res.json().catch(() => ({}));
          if (!res.ok || data?.success === false) throw new Error(data?.error || '读取收藏失败');
          const items = Array.isArray(data.results) ? data.results : [];
          if (currentAccountFavoritesKey() === key) {
            accountFavoritesCache = { key, at: Date.now(), items };
          }
          return items;
        })
        .finally(() => {
          if (accountFavoritesPrompt === prompt) accountFavoritesPrompt = null;
        });
      accountFavoritesPrompt = prompt;
      return prompt.promise;
    }

    function updateAccountFavoritesCache(seriesId, favorite) {
      const key = currentAccountFavoritesKey();
      if (!key || accountFavoritesCache.key !== key || !Array.isArray(accountFavoritesCache.items)) return;
      const id = String(seriesId);
      if (favorite) {
        if (!accountFavoritesCache.items.some(item => String(item.series_id) === id)) {
          const series = activeSeries.value || {};
          accountFavoritesCache.items = [{
            series_id: id,
            series_title: series.series_title || '',
            cover: series.cover || '',
            episode_count: Number(series.total) || 0,
            description: series.intro || '',
            source: 'account-favorite',
          }, ...accountFavoritesCache.items];
        }
      } else {
        accountFavoritesCache.items = accountFavoritesCache.items.filter(item => String(item.series_id) !== id);
      }
    }

    let accountLikesCache = { key: '', at: 0, items: null };
    let accountLikesPrompt = null;

    function invalidateAccountLikesCache() {
      accountLikesCache = { key: '', at: 0, items: null };
      accountLikesPrompt = null;
    }

    async function loadAccountLikes({ force = false } = {}) {
      const key = currentAccountFavoritesKey();
      if (!key) return [];
      if (!force && accountLikesCache.key === key && Array.isArray(accountLikesCache.items) && Date.now() - accountLikesCache.at < 60000) {
        return accountLikesCache.items;
      }
      if (!force && accountLikesPrompt && accountLikesPrompt.key === key) return accountLikesPrompt.promise;
      const prompt = { key, promise: null };
      prompt.promise = fetch('/api/account/likes', { headers: accountAuthHeaders(), cache: 'no-store' })
        .then(async res => {
          const data = await res.json().catch(() => ({}));
          if (!res.ok || data?.success === false) throw new Error(data?.error || '读取点赞失败');
          const ids = Array.isArray(data.series_ids)
            ? data.series_ids
            : (Array.isArray(data.results) ? data.results.map(item => item?.series_id) : []);
          const items = ids.map(String).filter(Boolean).map(series_id => ({ series_id }));
          if (currentAccountFavoritesKey() === key) {
            accountLikesCache = { key, at: Date.now(), items };
          }
          return items;
        })
        .finally(() => {
          if (accountLikesPrompt === prompt) accountLikesPrompt = null;
        });
      accountLikesPrompt = prompt;
      return prompt.promise;
    }

    function updateAccountLikesCache(seriesId, liked) {
      const key = currentAccountFavoritesKey();
      if (!key || accountLikesCache.key !== key || !Array.isArray(accountLikesCache.items)) return;
      const id = String(seriesId);
      if (liked) {
        if (!accountLikesCache.items.some(item => String(item.series_id) === id)) {
          accountLikesCache.items = [{ series_id: id }, ...accountLikesCache.items];
        }
      } else {
        accountLikesCache.items = accountLikesCache.items.filter(item => String(item.series_id) !== id);
      }
    }

    const LOCAL_HISTORY_KEY = 'hongguo_web_history_v1';
    function readLocalHistory() {
      try {
        const parsed = JSON.parse(localStorage.getItem(LOCAL_HISTORY_KEY) || '[]');
        return Array.isArray(parsed) ? parsed.filter(item => item && item.series_id) : [];
      } catch (_) { return []; }
    }
    function writeLocalHistory(list) {
      try { localStorage.setItem(LOCAL_HISTORY_KEY, JSON.stringify(list.slice(0, 200))); } catch (_) {}
    }
    // 按集记录本机播放进度：切换上下集/选集后回到看过的剧集时从上次进度续播
    const LOCAL_EPISODE_PROGRESS_KEY = 'hongguo_web_episode_progress_v1';
    let episodeProgressCache = null;
    function readEpisodeProgressMap() {
      if (episodeProgressCache) return episodeProgressCache;
      try {
        const parsed = JSON.parse(localStorage.getItem(LOCAL_EPISODE_PROGRESS_KEY) || '{}');
        episodeProgressCache = parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : {};
      } catch (_) { episodeProgressCache = {}; }
      return episodeProgressCache;
    }
    function writeEpisodeProgressMap(map) {
      episodeProgressCache = map;
      try { localStorage.setItem(LOCAL_EPISODE_PROGRESS_KEY, JSON.stringify(map)); } catch (_) {}
    }
    function episodeResumeSecFor(seriesId, episodeIndex) {
      const sid = String(seriesId || '');
      const idx = Number(episodeIndex) || 0;
      if (!sid || idx <= 0) return 0;
      const entry = readEpisodeProgressMap()[`${sid}:${idx}`];
      const pos = Number(entry?.positionSec ?? entry) || 0;
      return pos > 0 ? pos : 0;
    }
    function rememberEpisodeProgress(seriesId, episodeIndex, positionSec, durationSec) {
      const sid = String(seriesId || '');
      const idx = Number(episodeIndex) || 0;
      if (!sid || idx <= 0) return;
      const pos = Number(positionSec) || 0;
      const dur = Number(durationSec) || 0;
      if (!(pos > 0)) return;
      const key = `${sid}:${idx}`;
      const map = readEpisodeProgressMap();
      const finished = dur > 0 && (pos >= dur - 2 || pos / dur >= 0.98);
      if (finished) {
        if (key in map) { delete map[key]; writeEpisodeProgressMap(map); }
        return;
      }
      const old = Number(map[key]?.positionSec) || 0;
      if (Math.abs(old - pos) < 0.5) return;
      map[key] = { positionSec: pos, durationSec: dur, updatedAt: Date.now() };
      const keys = Object.keys(map);
      if (keys.length > 500) {
        keys.sort((a, b) => (Number(map[a]?.updatedAt) || 0) - (Number(map[b]?.updatedAt) || 0));
        for (const k of keys.slice(0, keys.length - 500)) delete map[k];
      }
      writeEpisodeProgressMap(map);
    }
    function clearEpisodeProgress(seriesId, episodeIndex) {
      const sid = String(seriesId || '');
      const idx = Number(episodeIndex) || 0;
      if (!sid || idx <= 0) return;
      const key = `${sid}:${idx}`;
      const map = readEpisodeProgressMap();
      if (key in map) { delete map[key]; writeEpisodeProgressMap(map); }
    }
    function getLocalHistoryEntry(seriesId) {
      const id = String(seriesId || '');
      if (!id) return null;
      return readLocalHistory().find(item => String(item.series_id) === id) || null;
    }
    function getLocalHistoryList() {
      return readLocalHistory().map(item => ({
        ...item,
        watched_index: Number(item.episode_index) || 0,
        episode_count: Number(item.episode_count) || 0,
      }));
    }
    function saveLocalHistoryProgress(payload) {
      const id = String(payload?.series_id || '');
      if (!id) return;
      const entry = {
        series_id: id,
        series_title: payload.series_title || '',
        cover: payload.cover || '',
        episode_index: Number(payload.episode_index) || 1,
        vid: payload.vid || '',
        position_sec: Math.max(0, Number(payload.position_sec) || 0),
        duration_sec: Math.max(0, Number(payload.duration_sec) || 0),
        episode_count: Number(payload.episode_count) || 0,
        updated_at: Date.now(),
      };
      const rest = readLocalHistory().filter(item => String(item.series_id) !== id);
      writeLocalHistory([entry, ...rest]);
    }

    let accountHistoryCache = { key: '', at: 0, items: null, map: new Map() };
    let accountHistoryPrompt = null;
    let localHistorySyncKey = '';
    let accountProgressInFlight = false;
    let lastAccountProgressAt = 0;

    function invalidateAccountHistoryCache() {
      accountHistoryCache = { key: '', at: 0, items: null, map: new Map() };
      accountHistoryPrompt = null;
      localHistorySyncKey = '';
      accountProgressInFlight = false;
      lastAccountProgressAt = 0;
    }

    function hasAccountHistoryCache() {
      const key = currentAccountFavoritesKey();
      return Boolean(key && accountHistoryCache.key === key && Array.isArray(accountHistoryCache.items));
    }

    function getAccountHistoryEntry(seriesId) {
      if (!hasAccountHistoryCache() || !seriesId) return null;
      return accountHistoryCache.map.get(String(seriesId)) || null;
    }

    async function loadAccountHistory({ force = false } = {}) {
      const key = currentAccountFavoritesKey();
      if (!key) return [];
      if (!force && accountHistoryCache.key === key && Array.isArray(accountHistoryCache.items) && Date.now() - accountHistoryCache.at < 15000) {
        return accountHistoryCache.items;
      }
      if (accountHistoryPrompt && accountHistoryPrompt.key === key && accountHistoryPrompt.force === force) return accountHistoryPrompt.promise;
      const prompt = { key, force, promise: null };
      prompt.promise = fetch(`/api/account/history?refresh=${force ? '1' : '0'}`, { headers: accountAuthHeaders(), cache: 'no-store' })
        .then(async res => {
          const data = await res.json().catch(() => ({}));
          if (!res.ok || data?.success === false) throw new Error(data?.error || '读取观看历史失败');
          const items = Array.isArray(data.results) ? data.results : [];
          if (currentAccountFavoritesKey() === key) {
            accountHistoryCache = {
              key,
              at: Date.now(),
              items,
              map: new Map(items.map(item => [String(item.series_id), item])),
            };
          }
          return items;
        })
        .finally(() => {
          if (accountHistoryPrompt === prompt) accountHistoryPrompt = null;
        });
      accountHistoryPrompt = prompt;
      return prompt.promise;
    }

    function updateAccountHistoryCacheProgress(entry) {
      const key = currentAccountFavoritesKey();
      if (!key || accountHistoryCache.key !== key || !Array.isArray(accountHistoryCache.items)) return;
      const id = String(entry.series_id);
      const prev = accountHistoryCache.map.get(id) || {};
      const next = {
        ...prev,
        series_id: id,
        series_title: entry.series_title || prev.series_title || '',
        cover: prev.cover || activeSeries.value?.cover || '',
        episode_count: Number(entry.episode_count) || Number(prev.episode_count) || 0,
        episode_index: Number(entry.episode_index) || 1,
        vid: String(entry.vid || ''),
        position_sec: Number(entry.position_sec) || 0,
        duration_sec: Number(entry.duration_sec) || 0,
        updated_at: Date.now(),
        source: 'account-history',
      };
      const items = [next, ...accountHistoryCache.items.filter(item => String(item.series_id) !== id)];
      accountHistoryCache = {
        ...accountHistoryCache,
        items,
        map: new Map(items.map(item => [String(item.series_id), item])),
      };
    }

    function syncAccountProgress(payload, periodic = false) {
      if (!account.value) return;
      if (!payload?.vid) return;
      const positionSec = Math.max(0, Number(payload.position_sec) || 0);
      const durationSec = Math.max(0, Number(payload.duration_sec) || 0);
      if (periodic && positionSec <= 0 && Number(payload.episode_index) <= 1) return;
      const now = Date.now();
      if (periodic && now - lastAccountProgressAt < 10000) return;
      if (periodic && accountProgressInFlight) return;
      if (periodic) lastAccountProgressAt = now;
      accountProgressInFlight = true;
      fetch('/api/account/progress', {
        method: 'POST',
        keepalive: !periodic,
        headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
        body: JSON.stringify({
          series_id: payload.series_id,
          series_title: payload.series_title,
          episode_index: payload.episode_index,
          vid: payload.vid,
          position_sec: positionSec,
          duration_sec: durationSec,
          episode_count: Math.max(
            Number(payload.episode_count) || 0,
            Number(activeEpisodes.value.length) || 0,
            Number(activeSeries.value?.total) || 0,
            Number(payload.episode_index) || 0,
          ),
        }),
      })
        .then(res => res.json().catch(() => ({})))
        .catch(() => {})
        .finally(() => { accountProgressInFlight = false; });
    }

    async function syncLocalHistoryToCloud() {
      const key = currentAccountFavoritesKey();
      if (!key || localHistorySyncKey === key) return;
      localHistorySyncKey = key;
      try {
        const res = await fetch('/api/account/history/sync-local', { method: 'POST', headers: accountAuthHeaders(), cache: 'no-store' });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) {
          localHistorySyncKey = '';
          return;
        }
        if (Number(data.failed) > 0 || Number(data.unverified) > 0) localHistorySyncKey = '';
        if (Number(data.uploaded) > 0 || Number(data.migrated) > 0) {
          try { await loadAccountHistory({ force: true }); } catch {}
          if (currentTab.value === 'history' && viewMode.value === 'catalog') loadCatalog();
        }
      } catch {
        localHistorySyncKey = '';
      }
    }

    function preloadAccountSyncData() {
      if (!account.value) return;
      loadAccountHistory().catch(() => {});
      syncLocalHistoryToCloud();
    }
    function stopAccountPolling() {
      clearTimeout(qrPollTimer); qrPollTimer = null;
      clearInterval(smsCountdownTimer); smsCountdownTimer = null;
      clearInterval(smsVerifyTimer); smsVerifyTimer = null;
      qrPollFailures = 0;
    }
    function resetLoginState() {
      qrImage.value = ''; qrLoginId.value = ''; qrStatus.value = ''; qrLoading.value = false;
      smsLoginId.value = ''; smsCode.value = ''; smsSending.value = false; smsLoggingIn.value = false;
      smsRetryAfter.value = 0; smsVerification.value = null; smsVerifyStatus.value = '';
    }
    async function cancelPendingLogin() {
      const ids = [qrLoginId.value, smsLoginId.value].filter(Boolean);
      for (const loginId of ids) {
        try { await fetch('/api/auth/cancel', { method: 'POST', headers: deviceHeaders({ 'Content-Type': 'application/json' }), body: JSON.stringify({ loginId }) }); } catch {}
      }
      resetLoginState();
    }
    function applySignedIn(data) {
      if (!data || (!data.token && !data.account)) return false;
      accountToken.value = data.token || '';
      clearLegacyStoredAccountToken();
      account.value = data.account || { id: '', nickname: '红果用户' };
      invalidateAccountFavoritesCache();
      invalidateAccountLikesCache();
      invalidateAccountHistoryCache();
      stopAccountPolling();
      resetLoginState();
      showAccountModal.value = false;
      accountError.value = '';
      accountSessions.value = [];
      notify('已登录红果账号');
      preloadAccountSyncData();
      reloadFeedForAccountChange();
      return true;
    }
    async function restoreAccount() {
      const legacyToken = readLegacyStoredAccountToken();
      const headers = { ...deviceHeaders() };
      if (legacyToken) headers.Authorization = `Bearer ${legacyToken}`;
      try {
        const res = await fetch('/api/auth/me', { headers, cache: 'no-store' });
        const data = await res.json().catch(() => ({}));
        if (res.ok && data?.signedIn && data.account) {
          account.value = data.account;
          clearLegacyStoredAccountToken();
          invalidateAccountFavoritesCache();
          invalidateAccountLikesCache();
          invalidateAccountHistoryCache();
          preloadAccountSyncData();
        } else {
          accountToken.value = '';
          account.value = null;
          clearLegacyStoredAccountToken();
          invalidateAccountFavoritesCache();
          invalidateAccountLikesCache();
          invalidateAccountHistoryCache();
        }
      } catch {}
    }
    function openAccountModal() {
      showAppMenu.value = false;
      showDeviceModal.value = false;
      accountError.value = '';
      showAccountModal.value = true;
      if (!account.value) {
        if (accountTab.value === 'sms') loadSmsRegions();
        else startQrLogin();
      }
    }

    const playbackPauseReasons = new Set();
    let overlayPausedVideoWasPlaying = false;
    function applyPlaybackPauseState(reason, shouldPause) {
      if (shouldPause) playbackPauseReasons.add(reason);
      else playbackPauseReasons.delete(reason);
      if (playbackPauseReasons.size > 0) {
        try {
          if (videoEl.value && typeof videoEl.value.pause === 'function' && !videoEl.value.paused) {
            overlayPausedVideoWasPlaying = true;
            videoEl.value.pause();
          }
        } catch (_) {}
        return;
      }
      const shouldResume = overlayPausedVideoWasPlaying;
      overlayPausedVideoWasPlaying = false;
      if (!shouldResume) return;
      if (viewMode.value !== 'theater' || videoErrorMessage.value || !videoEl.value) return;
      try {
        const result = videoEl.value.play();
        if (result && typeof result.catch === 'function') result.catch(() => {});
      } catch (_) {}
    }
    function pausePlaybackForSettingsPopup() {
      applyPlaybackPauseState('settingsPopup', true);
    }
    function resumePlaybackAfterSettingsPopup() {
      applyPlaybackPauseState('settingsPopup', false);
    }

    function openDeviceModal() {
      pausePlaybackForSettingsPopup();
      showAppMenu.value = false;
      showAccountModal.value = false;
      showDeviceModal.value = true;
      loadViewers();
      reportPresence();
    }

    function closeDeviceModal() {
      showDeviceModal.value = false;
      resumePlaybackAfterSettingsPopup();
    }

    function openLoginFromDeviceModal() {
      showDeviceModal.value = false;
      openAccountModal();
    }
    function closeAccountModal() {
      showAccountModal.value = false;
      stopAccountPolling();
      cancelPendingLogin();
      accountError.value = '';
    }
    async function switchAccountTab(tab) {
      if (accountTab.value === tab) return;
      accountTab.value = tab;
      accountError.value = '';
      stopAccountPolling();
      await cancelPendingLogin();
      if (tab === 'qr') startQrLogin();
      else loadSmsRegions();
    }
    async function loadSmsRegions() {
      try {
        const res = await fetch('/api/auth/regions');
        const data = await res.json().catch(() => ({}));
        if (res.ok && Array.isArray(data?.regions) && data.regions.length) smsRegions.value = data.regions;
      } catch {}
    }
    async function startQrLogin() {
      stopAccountPolling();
      if (qrLoginId.value) {
        try { await fetch('/api/auth/cancel', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ loginId: qrLoginId.value }) }); } catch {}
      }
      qrLoginId.value = '';
      qrImage.value = '';
      qrStatus.value = 'loading';
      qrLoading.value = true;
      accountError.value = '';
      try {
        const res = await fetch('/api/auth/qr/start', { method: 'POST', headers: deviceHeaders() });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || !data?.loginId) throw new Error(data?.error || '获取二维码失败，请稍后重试');
        qrLoginId.value = data.loginId;
        qrImage.value = data.image || '';
        qrStatus.value = 'pending';
        qrPollFailures = 0;
        scheduleQrPoll();
      } catch (err) {
        qrStatus.value = 'error';
        accountError.value = err.message || '获取二维码失败，请稍后重试';
      } finally {
        qrLoading.value = false;
      }
    }
    function scheduleQrPoll() {
      clearTimeout(qrPollTimer);
      const loginId = qrLoginId.value;
      if (!loginId || !showAccountModal.value) return;
      qrPollTimer = setTimeout(() => pollQrLogin(loginId), 2500);
    }
    async function pollQrLogin(loginId) {
      if (loginId !== qrLoginId.value || !showAccountModal.value) return;
      try {
        const res = await fetch(`/api/auth/qr/poll?loginId=${encodeURIComponent(loginId)}`, { headers: deviceHeaders() });
        const data = await res.json().catch(() => ({}));
        if (loginId !== qrLoginId.value) return;
        if (!res.ok) throw new Error(data?.error || '查询扫码状态失败');
        qrPollFailures = 0;
        if (data.status === 'signed-in') { applySignedIn(data); return; }
        if (data.status === 'expired') { qrStatus.value = 'expired'; accountError.value = '二维码已过期，请刷新后重试'; return; }
        if (data.status === 'cancelled') { qrStatus.value = 'cancelled'; accountError.value = '扫码已取消，请重新获取二维码'; return; }
        scheduleQrPoll();
      } catch (err) {
        qrPollFailures += 1;
        if (qrPollFailures >= 5) { accountError.value = err.message || '查询扫码状态失败，请重试'; return; }
        scheduleQrPoll();
      }
    }
    function stopSmsCountdown() { clearInterval(smsCountdownTimer); smsCountdownTimer = null; }
    function startSmsCountdown(seconds) {
      stopSmsCountdown();
      smsRetryAfter.value = Math.max(0, Number(seconds) || 0);
      if (smsRetryAfter.value <= 0) return;
      smsCountdownTimer = setInterval(() => {
        smsRetryAfter.value = Math.max(0, smsRetryAfter.value - 1);
        if (smsRetryAfter.value <= 0) stopSmsCountdown();
      }, 1000);
    }
    async function sendSmsCode() {
      if (smsSending.value || smsRetryAfter.value > 0) return;
      const phone = String(smsPhone.value || '').trim();
      if (!phone) { accountError.value = '请输入手机号'; return; }
      accountError.value = '';
      smsVerification.value = null; smsVerifyStatus.value = '';
      if (smsLoginId.value) await cancelPendingLogin();
      smsSending.value = true;
      try {
        const res = await fetch('/api/auth/sms/send', {
          method: 'POST', headers: deviceHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ regionCode: smsRegionCode.value, phone })
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data?.error || '发送验证码失败');
        if (data?.success === false) throw new Error(data?.error || '发送验证码失败');
        smsLoginId.value = data.loginId || '';
        startSmsCountdown(Number(data.retryAfter) || 60);
        notify('验证码已发送');
      } catch (err) {
        accountError.value = err.message || '发送验证码失败，请稍后重试';
      } finally {
        smsSending.value = false;
      }
    }
    async function loginWithSms() {
      if (smsLoggingIn.value) return;
      if (!smsLoginId.value) { accountError.value = '请先获取验证码'; return; }
      const code = String(smsCode.value || '').trim();
      if (!/^\d{4,8}$/.test(code)) { accountError.value = '请输入 4–8 位短信验证码'; return; }
      accountError.value = '';
      smsLoggingIn.value = true;
      try {
        const res = await fetch('/api/auth/sms/login', {
          method: 'POST', headers: deviceHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ loginId: smsLoginId.value, regionCode: smsRegionCode.value, phone: smsPhone.value, code })
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data?.error || '登录失败');
        if (data.status === 'signed-in') { applySignedIn(data); return; }
        if (data.status === 'mfa_required' && data.verification) {
          smsVerification.value = data.verification;
          smsVerifyStatus.value = data.verification.content ? '等待发送上行短信...' : '等待验证...';
          startSmsVerifyPolling();
          return;
        }
        if (data.success === false) throw new Error(data.error || '登录失败');
        accountError.value = data.error || '登录未完成，请重试';
      } catch (err) {
        accountError.value = err.message || '登录失败，请稍后重试';
      } finally {
        smsLoggingIn.value = false;
      }
    }
    function startSmsVerifyPolling() {
      clearInterval(smsVerifyTimer);
      const loginId = smsLoginId.value;
      if (!loginId) return;
      const tick = async () => {
        if (loginId !== smsLoginId.value || !showAccountModal.value) { clearInterval(smsVerifyTimer); smsVerifyTimer = null; return; }
        try {
          const res = await fetch('/api/auth/sms/verify', {
            method: 'POST', headers: deviceHeaders({ 'Content-Type': 'application/json' }),
            body: JSON.stringify({ loginId })
          });
          const data = await res.json().catch(() => ({}));
          if (!res.ok) { smsVerifyStatus.value = data?.error || '验证检测失败，稍后重试...'; return; }
          if (data.status === 'signed-in') { clearInterval(smsVerifyTimer); smsVerifyTimer = null; applySignedIn(data); return; }
          if (data.status === 'expired' || data.status === 'cancelled') {
            clearInterval(smsVerifyTimer); smsVerifyTimer = null;
            smsVerifyStatus.value = '验证已过期，请重新获取验证码';
            return;
          }
          smsVerifyStatus.value = '等待发送上行短信并完成验证...';
        } catch {}
      };
      smsVerifyTimer = setInterval(tick, 3000);
      tick();
    }
    async function loadAccountSessions(silent = false) {
      if (!account.value || accountSessionsLoading.value) return;
      if (!silent) accountSessionsLoading.value = true;
      try {
        const res = await fetch('/api/auth/sessions', { headers: accountAuthHeaders() });
        const data = await res.json().catch(() => ({}));
        if (res.status === 401) {
          accountToken.value = '';
          account.value = null;
          clearLegacyStoredAccountToken();
          accountSessions.value = [];
          reloadFeedForAccountChange();
          return;
        }
        if (res.ok && data?.success) accountSessions.value = Array.isArray(data.sessions) ? data.sessions : [];
      } catch {}
      finally { if (!silent) accountSessionsLoading.value = false; }
    }

    async function loadViewers(silent = false) {
      if (!silent) viewersLoading.value = true;
      try {
        const res = await fetch('/api/viewers', { headers: deviceHeaders(), cache: 'no-store' });
        const data = await res.json().catch(() => ({}));
        if (res.ok && data?.success) viewers.value = Array.isArray(data.viewers) ? data.viewers : [];
      } catch {}
      finally { if (!silent) viewersLoading.value = false; }
    }

    async function reportPresence() {
      if (typeof document !== 'undefined' && document.hidden) return;
      const payload = { playing: false, user_nickname: account.value?.nickname || '' };
      if (viewMode.value === 'theater' && activeSeries.value?.series_id) {
        payload.series_id = String(activeSeries.value.series_id);
        payload.series_title = activeSeries.value.series_title || '';
        payload.episode_index = Number(activeEpisodeIndex.value) || 0;
        payload.episode_count = Number(activeSeries.value.total || activeEpisodes.value.length) || 0;
        payload.playing = isPlaying.value === true;
      }
      try {
        await fetch('/api/presence', {
          method: 'POST',
          headers: deviceHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify(payload),
          keepalive: true,
        });
      } catch {}
    }

    function formatTrafficSpeed(bps) {
      const value = Math.max(0, Number(bps) || 0);
      if (value >= 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(2)} MB/s`;
      if (value >= 1024) return `${(value / 1024).toFixed(1)} KB/s`;
      return `${Math.round(value)} B/s`;
    }

    function formatTrafficVolume(bytes) {
      const value = Math.max(0, Number(bytes) || 0);
      if (value >= 1024 * 1024 * 1024) return `${(value / (1024 * 1024 * 1024)).toFixed(2)} GB`;
      if (value >= 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(2)} MB`;
      if (value >= 1024) return `${(value / 1024).toFixed(1)} KB`;
      return `${Math.round(value)} B`;
    }

    async function resetSessionTraffic(session) {
      if (!session?.id || trafficResetBusyId.value) return;
      trafficResetBusyId.value = String(session.id);
      try {
        const res = await fetch(`/api/auth/sessions/${encodeURIComponent(session.id)}/traffic/reset`, {
          method: 'POST',
          headers: accountAuthHeaders(),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '重置流量失败');
        accountSessions.value = accountSessions.value.map(item => (
          item.id === session.id
            ? { ...item, upload_total: 0, download_total: 0, total_bytes: 0 }
            : item
        ));
        notify('已重置该设备总流量');
      } catch (err) {
        notify(err.message || '重置流量失败，请稍后重试');
      } finally {
        trafficResetBusyId.value = '';
      }
    }

    function startEditSessionName(session) {
      if (!session?.id) return;
      editingSessionId.value = String(session.id);
      editingSessionName.value = String(session.device_name || '');
      nextTick(() => {
        try { document.querySelector('.account-session-name-input')?.focus?.(); } catch {}
      });
    }

    function cancelEditSessionName() {
      editingSessionId.value = '';
      editingSessionName.value = '';
    }

    async function saveSessionName(session) {
      if (!session?.id || sessionRenameBusy.value) return;
      const name = String(editingSessionName.value || '').trim();
      if (!name) { notify('设备标题不能为空'); return; }
      if (name.length > 30) { notify('设备标题最多 30 个字符'); return; }
      sessionRenameBusy.value = true;
      try {
        const res = await fetch(`/api/auth/sessions/${encodeURIComponent(session.id)}`, {
          method: 'PATCH',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ deviceName: name }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '保存设备标题失败');
        const updatedName = data.device_name || name;
        accountSessions.value = accountSessions.value.map(item => (
          item.id === session.id ? { ...item, device_name: updatedName } : item
        ));
        cancelEditSessionName();
        notify('设备标题已保存');
      } catch (err) {
        notify(err.message || '保存设备标题失败，请稍后重试');
      } finally {
        sessionRenameBusy.value = false;
      }
    }

    function clearClientLocalDataAndReload() {
      try {
        if (typeof localStorage !== 'undefined') localStorage.clear();
      } catch {}
      try {
        if (typeof document !== 'undefined') {
          document.cookie = `${DEVICE_ID_STORAGE_KEY}=; Max-Age=0; Path=/; SameSite=Lax`;
        }
      } catch {}
      accountToken.value = '';
      account.value = null;
      accountSessions.value = [];
      accountFavoritesCache = { key: '', at: 0, items: null };
      accountHistoryCache = { key: '', at: 0, items: null, map: new Map() };
      currentDramas.value = [];
      catalogBuffer = [];
      hasMore.value = false;
      searchHistory.value = [];
      showAccountModal.value = false;
      showDeviceModal.value = false;
      if (typeof window !== 'undefined' && typeof window.location?.reload === 'function') {
        window.location.reload();
      }
    }

    async function revokeAccountSession(session) {
      if (!session?.id || accountBusy.value) return;
      const isCurrent = Boolean(session.current);
      const confirmMessage = isCurrent
        ? '确定删除当前设备吗？删除后需要重新登录，本机保存的登录凭据、账号信息、历史、收藏等缓存数据都会清除。'
        : `确定删除「${session.device_name || '该设备'}」的登录吗？`;
      if (typeof window !== 'undefined' && !window.confirm(confirmMessage)) return;
      accountBusy.value = true;
      try {
        const res = await fetch(`/api/auth/sessions/${encodeURIComponent(session.id)}`, {
          method: 'DELETE', headers: accountAuthHeaders()
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '删除设备失败');
        if (data.removedCurrent || isCurrent) {
          notify('已删除当前设备，正在重置客户端...');
          clearClientLocalDataAndReload();
        } else {
          accountSessions.value = accountSessions.value.filter(item => item.id !== session.id);
          notify('已删除该设备登录');
        }
      } catch (err) {
        notify(err.message || '删除设备失败，请稍后重试');
      } finally { accountBusy.value = false; }
    }

    async function revokeAllDevices() {
      if (accountBusy.value) return;
      if (typeof window !== 'undefined' && !window.confirm('确定删除该账号在所有设备上的登录吗？本机也将需要重新登录，并清除本机缓存数据。')) return;
      accountBusy.value = true;
      try {
        const res = await fetch('/api/auth/sessions', { method: 'DELETE', headers: accountAuthHeaders() });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '删除全部设备失败');
        notify(`已删除全部设备（${data.removed || 0} 台），正在重置客户端...`);
        clearClientLocalDataAndReload();
      } catch (err) {
        notify(err.message || '删除全部设备失败，请稍后重试');
      } finally { accountBusy.value = false; }
    }

    async function clearLocalLoginInfo() {
      try { await fetch('/api/auth/logout', { method: 'POST', headers: accountAuthHeaders() }); } catch {}
      accountToken.value = '';
      account.value = null;
      accountSessions.value = [];
      clearLegacyStoredAccountToken();
      invalidateAccountFavoritesCache();
      invalidateAccountLikesCache();
      invalidateAccountHistoryCache();
      showAccountModal.value = false;
      showDeviceModal.value = false;
      reloadFeedForAccountChange();
      notify('已清空本机登录信息');
    }

    async function copyDeviceId() {
      const text = String(deviceId.value || '');
      if (!text) return;
      try {
        if (navigator.clipboard?.writeText) await navigator.clipboard.writeText(text);
        else {
          const input = document.createElement('input');
          input.value = text;
          document.body.appendChild(input);
          input.select();
          document.execCommand('copy');
          input.remove();
        }
        deviceCopied.value = true;
        setTimeout(() => { deviceCopied.value = false; }, 1500);
        notify('已复制本机设备串码');
      } catch { notify('复制失败，请手动选择复制'); }
    }

    async function logoutAccount() {
      if (accountBusy.value) return;
      if (typeof window !== 'undefined' && typeof window.confirm === 'function' &&
          !window.confirm('确定退出当前红果账号吗？')) return;
      accountBusy.value = true;
      try {
        await fetch('/api/auth/logout', { method: 'POST', headers: accountAuthHeaders() });
      } catch {}
      accountToken.value = '';
      account.value = null;
      accountSessions.value = [];
      clearLegacyStoredAccountToken();
      invalidateAccountFavoritesCache();
      invalidateAccountLikesCache();
      invalidateAccountHistoryCache();
      accountBusy.value = false;
      showAccountModal.value = false;
      showDeviceModal.value = false;
      isFavorited.value = false;
      isLiked.value = false;
      likeCount.value = 0;
      favoriteCount.value = 0;
      likeTouched = false;
      favoriteTouched = false;
      reloadFeedForAccountChange();
      notify('已清空本机登录信息');
    }
    function accountAvatarProxy(avatar) {
      const clean = String(avatar || '').trim();
      return clean ? `/api/account/avatar?url=${encodeURIComponent(clean)}` : '';
    }

    function onAccountAvatarError() {
      if (!account.value) return;
      account.value = { ...account.value, avatar: '' };
    }

    // ================= 网页端增强：随机连播 / 评论 / 弹幕发送 / 配置 =================
    async function loadAppConfig() {
      try {
        const res = await fetch('/api/config');
        const data = await res.json();
        if (res.ok && data) {
          prefetchNext.value = Math.max(0, Math.min(6, Number(data.prefetchNext ?? 2) || 0));
        }
      } catch {}
    }

    function toggleRandomMode() {
      randomMode.value = !randomMode.value;
      savePreferences({ randomMode: randomMode.value });
      showAppMenu.value = false;
      notify(randomMode.value ? '已开启随机连播：最后一集播完自动换下一部' : '已关闭随机连播');
    }

    async function playRandomSeries() {
      if (randomLoading.value) return;
      randomLoading.value = true;
      try {
        const category = ['hot-drama', 'real-drama', 'comic-drama', 'ai-drama'].includes(currentTab.value) ? currentTab.value : 'hot-drama';
        const exclude = activeSeries.value?.series_id || '';
        const res = await fetch(`/api/random/series?category=${encodeURIComponent(category)}&exclude=${encodeURIComponent(exclude)}`);
        const data = await res.json().catch(() => ({}));
        if (!res.ok || !data?.result?.series_id) throw new Error(data?.error || '随机播放失败');
        await openTheater(data.result);
        notify(`随机播放：《${data.result.series_title || ''}》`);
      } catch (err) {
        notify('随机播放失败：' + (err.message || '请稍后重试'));
      } finally {
        randomLoading.value = false;
      }
    }

    function scrollActiveEpisodeIntoView() {
      nextTick(() => {
        const grid = document.querySelector('#episode-sidebar .episode-grid');
        if (!grid) return;
        const btn = grid.querySelector('.episode-btn.active');
        if (!btn) return;
        const target = btn.offsetTop - (grid.clientHeight - btn.clientHeight) / 2;
        grid.scrollTop = Math.max(0, target);
      });
    }

    function openSidebarTab(tab) {
      sidebarTab.value = tab;
      if (tab === 'episodes') {
        sidebarOpen.value = true;
        scrollActiveEpisodeIntoView();
      } else if (tab === 'comments') {
        sidebarOpen.value = true;
        loadComments();
      } else if (tab === 'seasons') {
        loadReservationsForRelated();
      }
    }

    watch(
      () => [sidebarOpen.value, sidebarTab.value, activeEpisodeIndex.value, activeEpisodes.value.length],
      () => {
        if (sidebarOpen.value && sidebarTab.value === 'episodes') scrollActiveEpisodeIntoView();
      },
    );

    function currentEpisode() {
      return activeEpisodes.value.find(ep => ep.vid_index === activeEpisodeIndex.value) || null;
    }

    let commentsRequest = 0;
    function resetComments() {
      commentsRequest++;
      commentDanmakuSource = [];
      comments.value = [];
      commentsTotal.value = 0;
      commentsCursor.value = '';
      commentsHasMore.value = false;
      commentsError.value = '';
      commentsLoaded.value = false;
      replyStates.value = {};
      replyTarget.value = null;
      commentText.value = '';
      commentsKey = '';
    }

    const COMMENT_EMOJI_MAP = Object.freeze({
      '笑哭': '😂', '赞': '👍', '强': '👍', '弱': '👎', '爽': '😎', '酷': '😎',
      '捂脸': '🤦', '打脸': '🤦', '偷笑': '🤭', '捂嘴笑': '🤭', '送心': '💝',
      '爱心': '❤️', '心碎': '💔', '比心': '❤️', '大笑': '😆', '笑': '😄',
      '微笑': '🙂', '嘿嘿': '😁', '呲牙': '😁', '得意': '😄', '吃瓜': '🍉',
      '看戏': '🍉', '鼓掌': '👏', '吐': '🤮', '送花': '💐', '玫瑰': '🌹',
      '爱慕': '😍', '色': '😍', '委屈': '🥺', '可怜': '🥺', '飞吻': '😘',
      '快哭了': '😢', '流泪': '😭', '大哭': '😭', '哭': '😭', '奸笑': '😏',
      '机智': '😏', '没看够': '🤤', '尬笑': '😅', '汗': '😅', '狗头': '🐶',
      'doge': '🐶', '666': '👍', 'ok': '👌', 'OK': '👌', '思考': '🤔',
      '惊呆': '😱', '惊恐': '😱', '发怒': '😡', '怒': '😡', '白眼': '🙄',
      '困': '😪', '睡': '😴', '晕': '😵', '发呆': '😶', '害羞': '😊',
      '可爱': '🥰', '摸头': '🥰', '哇': '😮', '抱抱': '🤗', '握手': '🤝',
      '加油': '💪', '胜利': '✌️', '耶': '✌️', '打招呼': '👋', '再见': '👋',
      '拜拜': '👋', '感谢': '🙏', '祈祷': '🙏', '鞠躬': '🙇', '灵光一闪': '💡',
      '蛋糕': '🎂', '礼物': '🎁', '红包': '🧧', '钱': '💰', '咖啡': '☕',
      '啤酒': '🍺', '干杯': '🍻', '裂开': '💔', '骷髅': '💀', '调皮': '😜',
      '傲慢': '😤', '哼': '😤', '衰': '😩', '火箭': '🚀', '火': '🔥',
      '赞赞': '👍', '棒': '👍', '厉害': '👍', '鼓掌鼓掌': '👏',
    });
    const COMMENT_OFFICIAL_EMOJI_IDS = Object.freeze({
      '微笑': 1, '偷笑': 2, '笑': 3, '什么': 4, '害羞': 5,
      '爱慕': 6, '飞吻': 7, '奸笑': 8, '尬笑': 9, '思考': 10,
      '撇嘴': 11, '做鬼脸': 12, '酷': 13, '翻白眼': 14, '惊呆': 15,
      '震惊': 16, '送心': 17, '委屈': 18, '快哭了': 19, '笑哭': 20,
      '哭': 21, '大笑': 22, '舔屏': 23, '怒': 24, '捂脸': 25,
      '吐': 26, '恐惧': 27, '抓狂': 28, '敬礼': 29, '石化': 30,
      'OK': 31, '赞': 32, '爱心': 33, '伤心': 34, 'KISS': 35,
      '懂了': 36, '探究': 37, '重拳出击': 38, '吃瓜': 39, '盯': 40,
      '你细品': 41, '赶稿中': 42, '注意': 43, '饱了': 44, '码住': 45,
      '学会了': 46, '顶帖': 47, '求爆更': 48, '求关注': 49, '爽': 50,
      '鼓掌': 51, '没看够': 52, '送花': 53,
    });
    const COMMENT_OFFICIAL_EMOJI_BASE = 'https://lf3-static.bytednsdoc.com/obj/eden-cn/ukj-slcvu-oadvyn/ljhwZthlaukjlkulzlp/share/emoji/8662/emoji_dr_';
    function commentOfficialEmojiId(name) {
      return COMMENT_OFFICIAL_EMOJI_IDS[name] || COMMENT_OFFICIAL_EMOJI_IDS[String(name || '').toUpperCase()] || 0;
    }
    function parseCommentRichText(text) {
      const raw = String(text || '');
      if (!raw) return [];
      const segments = [];
      const pattern = /\[([^\[\]]{1,8})\]/g;
      let lastIndex = 0;
      let match;
      while ((match = pattern.exec(raw))) {
        const name = match[1];
        const emoji = COMMENT_EMOJI_MAP[name] || COMMENT_EMOJI_MAP[name.toLowerCase()];
        const officialId = commentOfficialEmojiId(name);
        if (!officialId && !emoji) continue;
        if (match.index > lastIndex) segments.push({ type: 'text', text: raw.slice(lastIndex, match.index) });
        segments.push({
          type: 'emoji',
          text: emoji || `[${name}]`,
          name,
          src: officialId ? `${COMMENT_OFFICIAL_EMOJI_BASE}${officialId}.png` : '',
        });
        lastIndex = pattern.lastIndex;
      }
      if (lastIndex < raw.length) segments.push({ type: 'text', text: raw.slice(lastIndex) });
      if (!segments.length) segments.push({ type: 'text', text: raw });
      return segments;
    }
    function onCommentEmojiError(event, fallback) {
      const target = event?.target;
      if (!target) return;
      const span = document.createElement('span');
      span.className = 'comment-emoji';
      span.textContent = fallback || '';
      target.replaceWith(span);
    }
    function replyCommentText(reply) {
      return `${reply?.reply_to_user ? '回复 @' + reply.reply_to_user + '：' : ''}${reply?.content || ''}`;
    }
    const commentImagePreview = ref('');
    function openCommentImage(url) {
      if (url) commentImagePreview.value = String(url);
    }
    function onCommentImageError(event) {
      if (event?.target) event.target.style.display = 'none';
    }

    function commentReplyState(c) {
      const id = c?.comment_id || '';
      return replyStates.value[id] || { open: false, items: [], nextCursor: '', hasMore: false, loading: false };
    }

    function setReplyState(id, state) {
      replyStates.value = { ...replyStates.value, [id]: state };
    }

    function commentPreviewReplies(comment) {
      return Array.isArray(comment?.preview_replies) ? comment.preview_replies : [];
    }

    function mergeReplyItems(previews, items) {
      const result = [];
      const seen = new Set();
      const push = item => {
        if (!item) return;
        const key = item.reply_id || item.comment_id || `${item.author || ''}|${item.created_at || ''}|${item.content || ''}`;
        if (seen.has(key)) return;
        seen.add(key);
        result.push(item);
      };
      (Array.isArray(previews) ? previews : []).forEach(push);
      (Array.isArray(items) ? items : []).forEach(push);
      result.sort((a, b) => (Number(a.created_at) || 0) - (Number(b.created_at) || 0));
      return result;
    }

    async function loadComments(force = false, append = false) {
      const seriesId = activeSeries.value?.series_id ? String(activeSeries.value.series_id) : '';
      const ep = currentEpisode();
      const vid = ep?.vid ? String(ep.vid) : '';
      if (!seriesId || !vid) return;
      const key = `${seriesId}:${vid}`;
      if (!force && !append && commentsLoaded.value && commentsKey === key) return;
      if (append && commentsLoading.value) return;
      if (!append) {
        if (commentsKey !== key) {
          comments.value = [];
          commentsTotal.value = 0;
          commentsCursor.value = '';
          commentsHasMore.value = false;
          replyStates.value = {};
          replyTarget.value = null;
        }
        commentsKey = key;
      }
      const request = ++commentsRequest;
      commentsLoading.value = true;
      commentsError.value = '';
      try {
        const cursor = append ? commentsCursor.value : '';
        const res = await fetch(`/api/comments?seriesId=${encodeURIComponent(seriesId)}&vid=${encodeURIComponent(vid)}&limit=30&cursor=${encodeURIComponent(cursor)}`);
        const data = await res.json().catch(() => ({}));
        if (request !== commentsRequest || commentsKey !== key) return;
        if (!res.ok || data?.success === false) throw new Error(data?.error || '评论加载失败');
        const items = Array.isArray(data.items) ? data.items : [];
        comments.value = append ? [...comments.value, ...items] : items;
        commentsTotal.value = (comments.value.length === 0 && !data.hasMore)
          ? 0
          : (Number(data.total) || comments.value.length);
        commentsCursor.value = data.nextCursor || '';
        commentsHasMore.value = Boolean(data.hasMore && data.nextCursor);
        commentsLoaded.value = true;
        commentDanmakuSource = [...comments.value];
        rebuildDanmakuPool();
      } catch (err) {
        if (request === commentsRequest && commentsKey === key) commentsError.value = err.message || '评论加载失败，请稍后重试';
      } finally {
        if (request === commentsRequest) commentsLoading.value = false;
      }
    }

    function loadMoreComments() {
      if (!commentsHasMore.value || commentsLoading.value) return;
      return loadComments(true, true);
    }

    async function loadReplies(comment, more = false) {
      const id = comment?.comment_id;
      if (!id) return;
      const seriesId = activeSeries.value?.series_id;
      const vid = currentEpisode()?.vid || '';
      const prev = commentReplyState(comment);
      if (prev.loading) return;
      const cursor = more ? prev.nextCursor : '';
      const next = { ...prev, open: true, loading: true };
      setReplyState(id, next);
      try {
        const res = await fetch(`/api/comments/replies?seriesId=${encodeURIComponent(seriesId)}&vid=${encodeURIComponent(vid)}&commentId=${encodeURIComponent(id)}&limit=20&cursor=${encodeURIComponent(cursor || '')}`);
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '回复加载失败');
        const items = Array.isArray(data.items) ? data.items : [];
        setReplyState(id, {
          ...next,
          loading: false,
          open: true,
          items: more
            ? mergeReplyItems(prev.items, items)
            : mergeReplyItems(commentPreviewReplies(comment), items),
          nextCursor: data.nextCursor || '',
          hasMore: Boolean(data.hasMore && data.nextCursor),
        });
      } catch (err) {
        setReplyState(id, { ...next, loading: false });
        notify('回复加载失败：' + (err.message || '请稍后重试'));
      }
    }

    function toggleReplies(comment) {
      const state = commentReplyState(comment);
      if (state.open) {
        setReplyState(comment.comment_id, { ...state, open: false });
      } else {
        const previews = commentPreviewReplies(comment);
        setReplyState(comment.comment_id, {
          ...state,
          open: true,
          items: state.items.length ? state.items : [...previews].sort((a, b) => (Number(a.created_at) || 0) - (Number(b.created_at) || 0)),
        });
        if (!state.items.length) loadReplies(comment, false);
      }
    }

    function startReply(comment) {
      if (!account.value) { openAccountModal(); notify('请先登录红果账号后再回复'); return; }
      replyTarget.value = { commentId: comment.comment_id, author: comment.author || '红果用户', userId: comment.user_id || '' };
      commentText.value = '';
      nextTick(() => {
        const input = document.querySelector('.comments-panel-header')?.parentElement?.querySelector('.comment-composer .comment-input');
        input?.focus?.();
      });
    }

    function cancelReply() {
      replyTarget.value = null;
      commentText.value = '';
    }

    async function submitComment() {
      if (!account.value) { openAccountModal(); notify('请先登录红果账号后再发表评论'); return; }
      if (commentSending.value) return;
      const text = String(commentText.value || '').trim();
      if (!text) return;
      if (text.length > 500) { notify('评论最多 500 字'); return; }
      const seriesId = activeSeries.value?.series_id;
      const videoId = currentEpisode()?.vid || '';
      if (!seriesId || !videoId) { notify('当前分集信息未就绪'); return; }
      commentSending.value = true;
      try {
        const res = await fetch('/api/comments', {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ seriesId, videoId, text, replyTarget: replyTarget.value }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '评论发送失败');
        notify(data.message || '评论已发送');
        const target = replyTarget.value;
        commentText.value = '';
        replyTarget.value = null;
        if (target?.commentId) {
          const parent = comments.value.find(c => c.comment_id === target.commentId);
          if (parent) {
            parent.reply_count = (Number(parent.reply_count) || 0) + 1;
            const state = commentReplyState(parent);
            setReplyState(parent.comment_id, { ...state, open: true, items: commentPreviewReplies(parent), nextCursor: '', hasMore: false });
            await loadReplies(parent, false);
          }
        }
        await loadComments(true, false);
      } catch (err) {
        notify(err.message || '评论发送失败，请稍后重试');
      } finally {
        commentSending.value = false;
      }
    }

    async function likeComment(comment) {
      if (!account.value) { openAccountModal(); notify('请先登录红果账号后再点赞'); return; }
      if (!comment.comment_id) return;
      const liked = !comment.liked;
      try {
        const res = await fetch('/api/comments/like', {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ commentId: comment.comment_id, videoId: currentEpisode()?.vid || '', liked }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '操作失败');
        comment.liked = liked;
        comment.likes = Math.max(0, Number(comment.likes || 0) + (liked ? 1 : -1));
      } catch (err) {
        notify(err.message || '点赞失败，请稍后重试');
      }
    }

    async function likeReply(reply, parent) {
      if (!account.value) { openAccountModal(); notify('请先登录红果账号后再点赞'); return; }
      const id = reply.reply_id || reply.comment_id;
      if (!id) return;
      const liked = !reply.liked;
      try {
        const res = await fetch('/api/comments/like', {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ commentId: id, videoId: currentEpisode()?.vid || '', liked }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '操作失败');
        reply.liked = liked;
        reply.likes = Math.max(0, Number(reply.likes || 0) + (liked ? 1 : -1));
        if (parent) setReplyState(parent.comment_id, { ...commentReplyState(parent) });
      } catch (err) {
        notify(err.message || '点赞失败，请稍后重试');
      }
    }

    async function deleteComment(comment) {
      if (!account.value || !comment.comment_id) return;
      if (typeof window !== 'undefined' && !window.confirm('确定删除这条评论吗？')) return;
      try {
        const res = await fetch(`/api/comments/${encodeURIComponent(comment.comment_id)}?kind=comments`, {
          method: 'DELETE', headers: accountAuthHeaders(),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '删除失败');
        comments.value = comments.value.filter(c => c.comment_id !== comment.comment_id);
        commentsTotal.value = Math.max(0, commentsTotal.value - 1);
        notify('评论已删除');
      } catch (err) {
        notify(err.message || '删除失败，请稍后重试');
      }
    }

    async function deleteReply(reply, parent) {
      if (!account.value) return;
      const id = reply.reply_id || reply.comment_id;
      if (!id) return;
      if (typeof window !== 'undefined' && !window.confirm('确定删除这条回复吗？')) return;
      try {
        const res = await fetch(`/api/comments/${encodeURIComponent(id)}?kind=replies`, {
          method: 'DELETE', headers: accountAuthHeaders(),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '删除失败');
        const state = commentReplyState(parent);
        setReplyState(parent.comment_id, { ...state, items: state.items.filter(r => (r.reply_id || r.comment_id) !== id) });
        notify('回复已删除');
      } catch (err) {
        notify(err.message || '删除失败，请稍后重试');
      }
    }

    function formatCommentTime(value) {
      const ts = Number(value);
      if (!Number.isFinite(ts) || ts <= 0) return '';
      const date = new Date(ts);
      const now = new Date();
      const diff = Math.max(0, now.getTime() - ts);
      if (diff < 60 * 1000) return '刚刚';
      if (diff < 60 * 60 * 1000) return `${Math.floor(diff / 60000)}分钟前`;
      if (diff < 24 * 60 * 60 * 1000) return `${Math.floor(diff / 3600000)}小时前`;
      if (diff < 48 * 60 * 60 * 1000) return '一天前';
      if (diff < 72 * 60 * 60 * 1000) return '两天前';
      const pad = n => String(n).padStart(2, '0');
      return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
    }

    async function sendDanmaku() {
      if (!account.value) { openAccountModal(); notify('请先登录红果账号后再发送弹幕'); return; }
      if (danmakuSending.value) return;
      const text = String(danmakuInput.value || '').trim();
      if (!text) return;
      if (text.length > 50) { notify('弹幕最多 50 字'); return; }
      const seriesId = activeSeries.value?.series_id;
      const ep = currentEpisode();
      if (!seriesId || !ep?.vid) { notify('当前分集信息未就绪'); return; }
      danmakuSending.value = true;
      try {
        const res = await fetch('/api/danmaku', {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({
            seriesId, videoId: ep.vid, text,
            offsetMs: Math.max(0, Math.round((Number(currentTime.value) || 0) * 1000)),
            durationMs: Math.max(0, Math.round((Number(duration.value) || 0) * 1000)),
          }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '弹幕发送失败');
        danmakuInput.value = '';
        notify(data.message || '弹幕已发送');
        loadDanmaku(true);
      } catch (err) {
        notify(err.message || '弹幕发送失败，请稍后重试');
      } finally {
        danmakuSending.value = false;
      }
    }

    function toggleAppMenu() {
      showAppMenu.value = !showAppMenu.value;
    }

    function closeAppMenu() {
      showAppMenu.value = false;
    }

    async function fetchDeviceInfo() {
      try {
        const response = await fetch('/api/device');
        const data = await response.json();
        if (data?.device_id) {
          currentDeviceId.value = data.device_id;
        }
      } catch (_) {}
    }

    // 手动更换匿名设备：注册一个全新的设备身份，用于设备鉴权受限/被限流时自助恢复。
    async function resetDevice() {
      showAppMenu.value = false;
      if (isResettingDevice.value) return;
      isResettingDevice.value = true;
      notify('正在注册并生成新设备信息...');
      try {
        const response = await fetch('/api/device/reset', { method: 'POST' });
        const data = await response.json().catch(() => ({}));
        if (!response.ok || !data?.success || !data?.device?.device_id) {
          throw new Error(data?.error || '更换设备信息失败，请稍后重试');
        }
        currentDeviceId.value = data.device.device_id;
        notify(`已更换设备信息：${data.device.device_id}`);
        reportClientLog('INFO', `用户通过菜单手动更换设备信息: ${data.device.device_id}`);
        // 若正处于剧场且当前剧集加载失败，换设备后自动重试当前剧集
        if (viewMode.value === 'theater' && videoErrorMessage.value && lastRequestedDrama) {
          openTheater(lastRequestedDrama);
        }
      } catch (err) {
        notify('更换设备信息失败：' + (err.message || '请稍后重试'));
      } finally {
        isResettingDevice.value = false;
      }
    }

    function openAboutModal() {
      pausePlaybackForSettingsPopup();
      showAppMenu.value = false;
      showAboutModal.value = true;
      fetch('/api/system/version').then(res => {
        if (!res.ok) throw new Error('version unavailable');
        return res.json();
      }).then(data => { appVersion.value = typeof data.version === 'string' ? data.version : ''; }).catch(() => { appVersion.value = ''; });
      fetchDeviceInfo();
    }

    function closeAboutModal() {
      showAboutModal.value = false;
      resumePlaybackAfterSettingsPopup();
    }

    function openDisclaimerModal() {
      pausePlaybackForSettingsPopup();
      showAppMenu.value = false;
      showDisclaimerModal.value = true;
    }
    function closeDisclaimerModal() {
      showDisclaimerModal.value = false;
      resumePlaybackAfterSettingsPopup();
    }

    function openShortcutsModal() {
      pausePlaybackForSettingsPopup();
      showAppMenu.value = false;
      showShortcutsModal.value = true;
    }

    function closeShortcutsModal() {
      showShortcutsModal.value = false;
      resumePlaybackAfterSettingsPopup();
    }

    async function openLogDir() {
      showAppMenu.value = false;
      try {
        const response = await fetch('/api/system/open-log-dir', { method: 'POST' });
        const res = await response.json();
        if (res?.success) {
          notify('已打开系统日志目录');
        } else {
          notify(res?.error || '未能打开日志目录');
        }
      } catch (e) {
        notify('打开日志目录失败');
      }
    }

    async function openLogFile() {
      showAppMenu.value = false;
      try {
        const response = await fetch('/api/system/open-log-file', { method: 'POST' });
        const res = await response.json();
        if (res?.success) {
          notify('已打开当前运行日志');
        } else {
          notify(res?.error || '未能打开运行日志');
        }
      } catch (e) {
        notify('打开运行日志失败');
      }
    }

    function openGithubRepo() {
      showAppMenu.value = false;
      window.open('https://github.com/bxwjn521/hongguo', '_blank');
    }

    // 自动播放首页：3 秒无操作后隐藏顶栏和简介栏，只保留画布与左上角剧集信息
    const flowHomeChromeVisible = ref(true);
    let flowHomeChromeHideTimer = null;
    const FLOW_HOME_CHROME_HIDE_MS = 3000;

    function clearFlowHomeChromeTimer() {
      clearTimeout(flowHomeChromeHideTimer);
      flowHomeChromeHideTimer = null;
    }

    function hideFlowHomeChrome() {
      clearFlowHomeChromeTimer();
      flowHomeChromeVisible.value = false;
    }

    function armFlowHomeChromeHideTimer() {
      clearFlowHomeChromeTimer();
      flowHomeChromeHideTimer = setTimeout(() => {
        flowHomeChromeHideTimer = null;
        flowHomeChromeVisible.value = false;
      }, FLOW_HOME_CHROME_HIDE_MS);
    }

    function showFlowHomeChrome() {
      if (!flowImmersive.value) return;
      flowHomeChromeVisible.value = true;
      armFlowHomeChromeHideTimer();
    }

    function handleFlowHomeUserActivity() {
      if (flowImmersive.value) showFlowHomeChrome();
    }

    watch(flowImmersive, active => {
      if (active) showFlowHomeChrome();
      else hideFlowHomeChrome();
    });

    const detailChromeVisible = ref(false);
    let detailChromeHideTimer = null;
    const DETAIL_CHROME_HIDE_MS = 3000;

    function clearDetailChromeTimer() {
      clearTimeout(detailChromeHideTimer);
      detailChromeHideTimer = null;
    }

    function hideDetailChrome() {
      clearDetailChromeTimer();
      detailChromeVisible.value = false;
    }

    function armDetailChromeHideTimer() {
      clearDetailChromeTimer();
      detailChromeHideTimer = setTimeout(() => {
        detailChromeHideTimer = null;
        detailChromeVisible.value = false;
      }, DETAIL_CHROME_HIDE_MS);
    }

    function showDetailChrome() {
      if (viewMode.value !== 'theater' || flowImmersive.value) {
        hideDetailChrome();
        return;
      }
      detailChromeVisible.value = true;
      armDetailChromeHideTimer();
    }

    function handleStagePointerEnter(event) {
      if (flowImmersive.value) { showFlowHomeChrome(); return; }
      if (isFullscreen.value) return;
      const type = event?.pointerType;
      if (type && type !== 'mouse') return;
      showDetailChrome();
    }

    function handleStagePointerMove(event) {
      if (flowImmersive.value) { showFlowHomeChrome(); return; }
      if (isFullscreen.value) return;
      const type = event?.pointerType;
      if (type && type !== 'mouse') return;
      showDetailChrome();
    }

    function handleStagePointerLeave(event) {
      if (flowImmersive.value) return;
      if (isFullscreen.value) return;
      const type = event?.pointerType;
      if (type && type !== 'mouse') return;
      hideDetailChrome();
    }

    function handleStagePointerDown(event) {
      if (flowImmersive.value) { showFlowHomeChrome(); return; }
      const type = event?.pointerType;
      if (!type || type === 'mouse') return;
      showDetailChrome();
    }

    function setControlsHidden(hidden) {
      isControlsHidden.value = hidden;
      if (typeof document !== 'undefined' && document.body?.classList) {
        document.body.classList.toggle('hide-cursor', Boolean(hidden && isFullscreen.value));
      }
    }

    function handleWindowMouseMove(event) {
      // 真实鼠标位移视为用户主动交互，解除连播锁；合成事件（切集时元素替换）坐标不变，不解除。
      // 首次有效坐标仅建立基线：lastMouseX/Y 为 -1 时若直接判定位移，会把切集后停在播放器上的
      // 首个鼠标事件误判为用户移动，导致锁被提前解除、播放条弹出。
      const x = event?.clientX;
      const y = event?.clientY;
      let pointerMoved = false;
      if (typeof x === 'number' && typeof y === 'number') {
        if (lastMouseX < 0 || lastMouseY < 0) {
          lastMouseX = x;
          lastMouseY = y;
          pointerMoved = true;
        } else if (x !== lastMouseX || y !== lastMouseY) {
          lastMouseX = x;
          lastMouseY = y;
          autoAdvanceControlsLocked = false;
          pointerMoved = true;
        }
      }
      if (pointerMoved && flowImmersive.value) showFlowHomeChrome();
      if (isFullscreen.value) {
        if (isControlsHidden.value) resetControlsTimer();
        // 全屏下默认不显示悬浮控件；鼠标移动时只唤醒左上剧集信息与右下收藏（各 3 秒后自动隐藏）
        if (pointerMoved && viewMode.value === 'theater' && !flowImmersive.value) {
          showDetailChrome();
        }
      }
    }

    function clearControlsTimer() {
      clearTimeout(controlsHideTimer);
    }

    function lockControlsForAutoAdvance() {
      autoAdvanceControlsLocked = true;
    }

    function unlockControls() {
      autoAdvanceControlsLocked = false;
    }

    // 仅重置“空闲后自动隐藏”计时器，不改变当前控件显隐状态。
    function armControlsHideTimer() {
      clearTimeout(controlsHideTimer);
      if (isFullscreen.value && isPlaying.value && !isScrubbing.value) {
        controlsHideTimer = setTimeout(() => {
          if (isFullscreen.value && isPlaying.value && !isScrubbing.value) {
            setControlsHidden(true);
          }
        }, 2500);
      }
    }

    function resetControlsTimer() {
      // 自动连播锁存在期间：只重排自动隐藏计时，不唤醒控件；用户主动操作会先解锁再走到这里。
      if (isControlsHidden.value && !autoAdvanceControlsLocked) {
        setControlsHidden(false);
      }
      armControlsHideTimer();
    }
    function previewSeek(event) {
      const rect = event.currentTarget.getBoundingClientRect();
      const fraction = rect.width ? Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width)) : 0;
      previewPercent.value = fraction * 100;
      previewTime.value = fraction * duration.value;
      showPreview.value = true;
    }
    function seekFromSlider(event) {
      if (!videoEl.value || !Number.isFinite(duration.value) || duration.value <= 0) return;
      seekToTime(Number(event.target.value));
      danmakuEngine?.seek?.();
    }
    function startScrubbing(event) {
      isScrubbing.value = true;
      setControlsHidden(false);
      clearTimeout(controlsHideTimer);
      event.target.setPointerCapture?.(event.pointerId);
    }
    function finishScrubbing(event) {
      isScrubbing.value = false;
      showPreview.value = false;
      saveProgressNow();
      event?.target?.blur?.();
      keepPlayerFocus();
      danmakuEngine?.seek?.();
      resetControlsTimer();
    }
    function notify(message) {
      toastText.value = message;
      clearTimeout(toastTimer);
      toastTimer = setTimeout(() => { toastText.value = ''; }, 4000);
    }
    function showOSD(message) {
      osdMessage.value = message;
      clearTimeout(osdTimer);
      osdTimer = setTimeout(() => { osdMessage.value = ''; }, 1000);
    }
    function showEpisodeOsd() {
      const total = activeSeries.value?.total || activeEpisodes.value.length;
      if (!activeEpisodeIndex.value || !total) return;
      episodeOsd.value = `${activeEpisodeIndex.value}/${total}`;
      clearTimeout(episodeOsdTimer);
      episodeOsdTimer = setTimeout(() => { episodeOsd.value = ''; }, 2000);
    }
    function fullscreenChanged() {
      const active = Boolean(typeof document !== 'undefined' && document.fullscreenElement);
      isFullscreen.value = active;
      unlockControls();
      hideDetailChrome();
      if (!active) {
        fullscreenExitAt = Date.now();
        setControlsHidden(false);
        clearTimeout(controlsHideTimer);
      } else {
        resetControlsTimer();
      }
    }
    function reportClientLog(level, message, extra) {
      try {
        fetch('/api/client-log', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ level, tag: 'ClientPlayer', message, extra })
        }).catch(() => {});
      } catch (_) {}
    }

    // 当前选集分组
    const currentGroup = ref({ start: 1, end: 30 });
    const streamRefreshTick = ref(0);
    let bytevc2Session = null;
    let bytevc2Fallback = null;
    let bytevc2FallbackActive = false;

    function probeHevcSupportSync() {
      try {
        const probe = document?.createElement?.('video');
        if (!probe || typeof probe.canPlayType !== 'function') return true;
        return Boolean(
          probe.canPlayType('video/mp4; codecs="hvc1.1.6.L120.90"') ||
          probe.canPlayType('video/mp4; codecs="hev1.1.6.L120.90"')
        );
      } catch (_) {
        return true;
      }
    }

    const hevcSupported = ref(probeHevcSupportSync());
    let runtimeHevcFallbackTriggered = false;

    if (hevcSupported.value && typeof navigator !== 'undefined' && typeof navigator.mediaCapabilities?.decodingInfo === 'function') {
      navigator.mediaCapabilities.decodingInfo({
        type: 'file',
        video: {
          contentType: 'video/mp4; codecs="hvc1.1.6.L120.90"',
          width: 1080,
          height: 1920,
          bitrate: 400000,
          framerate: 30
        }
      }).then(info => {
        if (info && info.supported === false) {
          hevcSupported.value = false;
        }
      }).catch(() => {});
    }

    // 当前播放直链 (通过本地边下边解代理)
    const currentStreamUrl = computed(() => {
      const ep = activeEpisodes.value.find(e => e.vid_index === activeEpisodeIndex.value);
      if (!ep || !ep.vid) return '';
      // 仅预热紧邻的下一集，video_tab 每次只解析一集。
      const nextEp = activeEpisodes.value.find(e => e.vid_index === activeEpisodeIndex.value + 1);
      const params = [];
      if (window.Bytevc2Stream?.supported()) params.push('mse=1');
      if (!hevcSupported.value) params.push('hevc=0');
      if (videoQuality.value !== 'auto') params.push(`quality=${encodeURIComponent(videoQuality.value)}`);
      // 自动播放流内首页/详情页共用同一个视频地址（不带 next_vid），切换视图不重建视频，保持当前集与进度连续；
      // 收藏/历史/搜索等非自动播放流详情页保持原有 next_vid 预取
      if (nextEp?.vid && !autoFlowActive.value) params.push(`next_vid=${encodeURIComponent(nextEp.vid)}`);
      if (streamRefreshTick.value > 0) params.push(`refresh=${streamRefreshTick.value}`);
      // 首页已提前缓存到浏览器内存的第一集直接走本地 Blob，滑过去可立即起播
      const cachedBlobUrl = streamRefreshTick.value === 0 ? homeEpisodeBlobUrls.get(String(ep.vid)) : '';
      if (cachedBlobUrl) return cachedBlobUrl;
      return `/api/stream/${ep.vid}${params.length ? '?' + params.join('&') : ''}`;
    });

    const playedPercent = computed(() => {
      if (!duration.value || duration.value <= 0) return 0;
      return Math.min(100, (currentTime.value / duration.value) * 100);
    });

    // 分集按 30 集一组分组
    const episodeGroups = computed(() => {
      const total = activeEpisodes.value.length;
      if (total === 0) return [];
      const groups = [];
      const size = 30;
      for (let i = 1; i <= total; i += size) {
        groups.push({
          start: i,
          end: Math.min(i + size - 1, total)
        });
      }
      return groups;
    });

    // 当前分组下的集数列表
    const currentGroupEpisodes = computed(() => {
      const { start, end } = currentGroup.value;
      return activeEpisodes.value.filter(e => e.vid_index >= start && e.vid_index <= end);
    });

    // ================= 目录与数据获取 =================

    function buildFilterQuery(page) {
      const parts = [`page=${page}`];
      for (const [key, value] of Object.entries(filterSelections.value || {})) {
        const values = Array.isArray(value) ? value : [value];
        for (const item of values) {
          if (item) parts.push(`${encodeURIComponent(key)}=${encodeURIComponent(item)}`);
        }
      }
      return parts.join('&');
    }

    function isMultiFilterType(type) {
      return MULTI_FILTER_TYPES.has(type);
    }

    function isFilterSelected(type, id) {
      const value = filterSelections.value?.[type];
      if (!id) return Array.isArray(value) ? value.length === 0 : !value;
      if (Array.isArray(value)) return value.includes(id);
      return value === id;
    }

    function filterRowShowsAll(row) {
      return row.type !== 'sort' && row.label !== '推荐';
    }

    function seedFilterDefaults(rows) {
      const next = { ...(filterSelections.value || {}) };
      let changed = false;
      for (const row of Array.isArray(rows) ? rows : []) {
        if (filterRowShowsAll(row)) continue;
        const items = Array.isArray(row.items) ? row.items : [];
        if (!items.length) continue;
        const current = next[row.type];
        const has = Array.isArray(current) ? current.length > 0 : Boolean(current);
        if (!has) {
          next[row.type] = items[0].id;
          changed = true;
        }
      }
      if (changed) filterSelections.value = next;
      return changed;
    }

    function getPosterListSource() {
      const tab = currentTab.value;
      if (submittedKeyword) {
        return {
          kind: 'server',
          shape: 'search',
          url: page => `/api/search?keyword=${encodeURIComponent(submittedKeyword)}&page=${page}`,
        };
      }
      if (tab === 'reservation-online') {
        if (!account.value) return { kind: 'empty' };
        return {
          kind: 'server',
          shape: 'reservation',
          withAuth: true,
          url: page => `/api/reservations?page=${page}&online=1`,
        };
      }
      if (tab === 'rankings') {
        return {
          kind: 'server',
          shape: isActorRanking.value ? 'ranking-actors' : 'catalog',
          withAuth: true,
          url: page => `/api/rankings/list?group=${encodeURIComponent(rankingGroup.value)}&board=${encodeURIComponent(rankingBoard.value)}&gender=${encodeURIComponent(rankingGender.value)}&page=${page}`,
        };
      }
      if (tab === 'filters') {
        return {
          kind: 'server',
          shape: 'catalog',
          withAuth: true,
          url: page => `/api/filters/list?${buildFilterQuery(page)}`,
        };
      }
      if (tab === 'reservations') {
        if (!account.value) return { kind: 'empty' };
        return {
          kind: 'server',
          shape: 'reservation',
          withAuth: true,
          url: page => `/api/reservations?page=${page}&online=${reservationOnline.value ? '1' : '0'}`,
        };
      }
      if (tab === 'favorites') {
        if (!account.value) return { kind: 'empty' };
        return { kind: 'account', url: () => '/api/account/favorites' };
      }
      if (tab === 'history' && account.value) {
        return { kind: 'account-history', url: () => '/api/account/history' };
      }
      if (tab === 'history') {
        return { kind: 'local', url: () => '/api/history' };
      }
      return {
        kind: 'server',
        shape: 'catalog',
        withAuth: true,
        url: page => `/api/catalog?category=${tab}&page=${page}`,
      };
    }

    function reservationCacheKey(tab = currentTab.value, online = reservationOnline.value) {
      if (!account.value) return '';
      const aid = String(account.value?.id || account.value?.user_id || account.value?.nickname || 'account');
      if (tab === 'reservation-online') return `${aid}:online`;
      if (tab === 'reservations') return `${aid}:mine:${online ? '1' : '0'}`;
      return '';
    }

    function saveReservationCache() {
      const key = reservationCacheKey();
      if (!key) return;
      reservationListCache.set(key, {
        items: catalogBuffer.map(item => ({ ...item })),
        page: catalogServerPage,
        serverHasMore: catalogServerHasMore,
        visible: posterVisibleCount,
      });
    }

    function restoreReservationCache(key) {
      const cached = key ? reservationListCache.get(key) : null;
      if (!cached) return false;
      catalogRequest++;
      loadingCatalog.value = false;
      loadingMoreCatalog.value = false;
      catalogError.value = null;
      catalogBuffer = cached.items.map(item => ({ ...item }));
      catalogServerPage = cached.page || 0;
      catalogServerHasMore = !!cached.serverHasMore;
      posterVisibleCount = cached.visible || POSTER_BATCH_SIZE;
      syncPosterVisible();
      return true;
    }

    function syncPosterVisible() {
      currentDramas.value = catalogBuffer.slice(0, posterVisibleCount);
      hasMore.value = catalogBuffer.length > posterVisibleCount || catalogServerHasMore;
      nextTick(() => updateBackToTopVisibility());
    }

    function updateBackToTopVisibility() {
      if (viewMode.value !== 'catalog' || currentTab.value === 'actors' || isAutoFlowTab.value || isActorRanking.value || currentDramas.value.length <= BACK_TO_TOP_AFTER_COUNT) {
        showBackToTop.value = false;
        return;
      }
      if (typeof window === 'undefined') {
        showBackToTop.value = false;
        return;
      }
      const cards = typeof document !== 'undefined' && typeof document.querySelectorAll === 'function'
        ? document.querySelectorAll('.catalog-container .drama-card')
        : null;
      const reference = cards && cards.length > BACK_TO_TOP_AFTER_COUNT ? cards[BACK_TO_TOP_AFTER_COUNT] : null;
      if (reference && typeof reference.getBoundingClientRect === 'function') {
        const viewportHeight = Number(window.innerHeight) || 0;
        const top = Number(reference.getBoundingClientRect().top) || 0;
        showBackToTop.value = top <= viewportHeight * 0.85;
      } else {
        const scrollY = Number(window.scrollY ?? window.pageYOffset ?? 0);
        showBackToTop.value = scrollY >= 900;
      }
    }

    function scrollToCatalogTop() {
      showBackToTop.value = false;
      window.scrollTo?.({ top: 0, behavior: 'smooth' });
    }

    async function refreshMineList() {
      if (!isMineTab.value || mineRefreshing.value || loadingCatalog.value) return;
      mineRefreshing.value = true;
      try {
        await loadCatalog();
      } finally {
        mineRefreshing.value = false;
      }
    }

    async function refreshReservationOnline() {
      if (currentTab.value !== 'reservation-online' || reservationOnlineRefreshing.value || loadingCatalog.value) return;
      reservationOnlineRefreshing.value = true;
      try {
        await loadCatalog();
      } finally {
        reservationOnlineRefreshing.value = false;
      }
    }

    async function fetchNextPosterPage(request, src) {
      const page = catalogServerPage + 1;
      const response = await fetch(src.url(page), src.withAuth ? { headers: accountAuthHeaders() } : undefined);
      if (!response.ok) throw new Error(`加载失败 (${response.status})`);
      const data = await response.json();
      if (request !== catalogRequest) return 0;
      if (currentTab.value === 'filters' && Array.isArray(data?.selectorRows) && data.selectorRows.length) {
        filterRows.value = data.selectorRows;
        const allowedValues = new Map(data.selectorRows.map(row => [row.type, new Set((row.items || []).map(item => item.id))]));
        const pruned = {};
        for (const [key, value] of Object.entries(filterSelections.value || {})) {
          const allowed = allowedValues.get(key);
          if (!allowed) continue;
          if (Array.isArray(value)) {
            const kept = value.filter(item => allowed.has(item));
            if (kept.length) pruned[key] = kept;
          } else if (value && allowed.has(value)) {
            pruned[key] = value;
          }
        }
        filterSelections.value = pruned;
        if (currentTab.value === 'filters' && seedFilterDefaults(data.selectorRows)) {
          filterDefaultsReload = true;
          return 0;
        }
      }
      let items = [];
      let more = false;
      if (Array.isArray(data)) {
        items = data.map(item => ({ ...item, watched_index: item.episode_index }));
      } else {
        if (src.shape === 'reservation') {
          if (data?.success === false) throw new Error(data.error || '加载预约失败');
        } else if (data?.error || data?.success === false) {
          throw new Error(data?.error || '加载失败');
        }
        if (src.shape === 'ranking-actors') {
          if (!Array.isArray(data?.actors)) throw new Error('加载演员榜单失败');
          items = data.actors;
        } else {
          items = Array.isArray(data?.results) ? data.results : [];
        }
        more = !!data?.hasMore;
      }
      catalogServerPage = page;
      currentPage.value = page;
      catalogServerHasMore = more;
      if (items.length) catalogBuffer = catalogBuffer.concat(items);
      return items.length;
    }

    async function loadCatalog() {
      const request = ++catalogRequest;
      filterDefaultsReload = false;
      loadingCatalog.value = true;
      loadingMoreCatalog.value = false;
      catalogError.value = null;
      posterVisibleCount = POSTER_BATCH_SIZE;
      catalogBuffer = [];
      catalogServerPage = 0;
      catalogServerHasMore = false;
      currentPage.value = 1;
      currentDramas.value = [];
      hasMore.value = false;
      try {
        const src = getPosterListSource();
        if (src.kind === 'empty') return;
        if (src.kind === 'account') {
          const items = await loadAccountFavorites({ force: true });
          if (request !== catalogRequest) return;
          catalogBuffer = items.map(item => ({
            ...item,
            episode_count: Number(item.episode_count || item.total) || 0,
          }));
          syncPosterVisible();
          return;
        }
        if (src.kind === 'account-history') {
          syncLocalHistoryToCloud();
          const items = await loadAccountHistory({ force: true });
          if (request !== catalogRequest) return;
          catalogBuffer = items.map(item => ({
            ...item,
            watched_index: Number(item.episode_index) || 0,
            episode_count: Number(item.episode_count) || 0,
          }));
          syncPosterVisible();
          return;
        }
        if (src.kind === 'local') {
          const response = await fetch(src.url(), { headers: accountAuthHeaders() });
          if (!response.ok) throw new Error(`加载失败 (${response.status})`);
          const data = await response.json();
          if (request !== catalogRequest) return;
          catalogBuffer = Array.isArray(data)
            ? data.map(item => ({ ...item, watched_index: item.episode_index }))
            : [];
          syncPosterVisible();
          return;
        }
        catalogServerHasMore = true;
        // 首屏默认展示 18 项：若上游单页不足 18 项则自动补页
        while (catalogBuffer.length < POSTER_BATCH_SIZE && catalogServerHasMore) {
          const added = await fetchNextPosterPage(request, src);
          if (request !== catalogRequest) return;
          if (filterDefaultsReload) {
            filterDefaultsReload = false;
            await loadCatalog();
            return;
          }
          if (!added) break;
        }
        syncPosterVisible();
        saveReservationCache();
      } catch (err) {
        if (request !== catalogRequest) return;
        console.error('加载短剧列表失败:', err);
        catalogError.value = err.message || '加载短剧列表失败，请重试';
        catalogBuffer = [];
        currentDramas.value = [];
        hasMore.value = false;
      } finally {
        if (request === catalogRequest) {
          loadingCatalog.value = false;
          nextTick(() => { checkCatalogAutoLoad(); updateBackToTopVisibility(); });
        }
      }
    }

    async function loadMoreCatalog() {
      if (loadingCatalog.value || loadingMoreCatalog.value || !hasMore.value) return;
      if (viewMode.value !== 'catalog' || isAutoFlowTab.value || currentTab.value === 'actors') return;
      const request = catalogRequest;
      const src = getPosterListSource();
      const nextVisible = posterVisibleCount + POSTER_BATCH_SIZE;
      // 本地列表（历史/收藏）或缓冲区已足够：直接追加展示
      if (src.kind !== 'server' || catalogBuffer.length >= nextVisible || !catalogServerHasMore) {
        posterVisibleCount = nextVisible;
        syncPosterVisible();
        nextTick(() => checkCatalogAutoLoad());
        return;
      }
      loadingMoreCatalog.value = true;
      try {
        while (catalogBuffer.length < nextVisible && catalogServerHasMore) {
          const added = await fetchNextPosterPage(request, src);
          if (request !== catalogRequest) return;
          if (!added) break;
        }
        if (request !== catalogRequest) return;
        posterVisibleCount = nextVisible;
        syncPosterVisible();
        saveReservationCache();
      } catch (err) {
        if (request === catalogRequest) {
          console.error('加载短剧列表失败:', err);
          notify(err.message || '加载更多失败，请稍后重试');
        }
      } finally {
        if (request === catalogRequest) {
          loadingMoreCatalog.value = false;
          nextTick(() => checkCatalogAutoLoad());
        }
      }
    }

    function checkCatalogAutoLoad() {
      if (viewMode.value !== 'catalog' || currentTab.value === 'actors' || isAutoFlowTab.value) return;
      if (loadingCatalog.value || loadingMoreCatalog.value || !hasMore.value) return;
      const el = catalogSentinel.value;
      if (!el || typeof el.getBoundingClientRect !== 'function') return;
      const viewportHeight = Number(window.innerHeight) || 0;
      if (el.getBoundingClientRect().top <= viewportHeight + 320) loadMoreCatalog();
    }

    async function loadRankingMeta() {
      if (rankingMetaLoading.value) return;
      rankingMetaLoading.value = true;
      rankingMetaError.value = '';
      try {
        const res = await fetch('/api/rankings/meta');
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false || !Array.isArray(data?.groups) || !data.groups.length) {
          throw new Error(data?.error || '加载榜单失败');
        }
        rankingMeta.value = { groups: data.groups };
        const groups = data.groups;
        const group = groups.find(item => item.id === rankingGroup.value) || groups[0];
        rankingGroup.value = group.id;
        const boards = group.boards || [];
        const board = boards.find(item => item.id === rankingBoard.value) || boards[0];
        rankingBoard.value = board?.id || '';
        const genders = board?.genders || [];
        if (!genders.length) rankingGender.value = '';
        else if (!genders.some(item => item.id === rankingGender.value)) rankingGender.value = genders[0].id;
        if (currentTab.value === 'rankings') loadCatalog();
      } catch (err) {
        rankingMetaError.value = err.message || '加载榜单失败';
        rankingMeta.value = { groups: [] };
      } finally {
        rankingMetaLoading.value = false;
      }
    }

    function retryRankingMeta() {
      if (rankingGroups.value.length) {
        loadRankingMeta();
        loadCatalog();
      } else {
        loadRankingMeta();
      }
    }

    function syncRankingGender(board) {
      const genders = board?.genders || [];
      rankingGender.value = genders.length ? genders[0].id : '';
    }

    function selectRankingGroup(id) {
      if (!id || rankingGroup.value === id) return;
      rankingGroup.value = id;
      const group = rankingGroups.value.find(item => item.id === id);
      const boards = group?.boards || [];
      const board = boards[0];
      rankingBoard.value = board?.id || '';
      syncRankingGender(board);
      loadCatalog();
    }

    function selectRankingBoard(id) {
      if (!id || rankingBoard.value === id) return;
      rankingBoard.value = id;
      syncRankingGender(currentRankingBoards.value.find(item => item.id === id));
      loadCatalog();
    }

    function selectRankingGender(id) {
      const value = id || '';
      if (rankingGender.value === value) return;
      rankingGender.value = value;
      loadCatalog();
    }

    function selectFilterOption(type, id) {
      if (!type) return;
      const current = filterSelections.value?.[type];
      if (type === 'genre') {
        // 官方切换题材后会刷新其余筛选行，这里同步清空其他条件并重新加载
        filterSelections.value = (!id || current === id) ? {} : { genre: id };
        loadCatalog();
        return;
      }
      const next = { ...(filterSelections.value || {}) };
      if (isMultiFilterType(type)) {
        const list = Array.isArray(current) ? [...current] : (current ? [current] : []);
        if (!id) {
          delete next[type];
        } else {
          const index = list.indexOf(id);
          if (index >= 0) list.splice(index, 1);
          else list.push(id);
          if (list.length) next[type] = list;
          else delete next[type];
        }
      } else if (!id || current === id) {
        delete next[type];
      } else {
        next[type] = id;
      }
      filterSelections.value = next;
      loadCatalog();
    }

    let catalogScrollRaf = 0;
    function handleCatalogScroll() {
      if (catalogScrollRaf) return;
      if (typeof window.requestAnimationFrame === 'function') {
        catalogScrollRaf = window.requestAnimationFrame(() => {
          catalogScrollRaf = 0;
          checkCatalogAutoLoad();
          updateBackToTopVisibility();
        });
      } else {
        checkCatalogAutoLoad();
        updateBackToTopVisibility();
      }
    }

    // ================= 正常自动起播（不自动静音） =================
    function attemptAutoplay(video) {
      if (!video) return;
      if (isPageHidden() || playbackPauseReasons.has('background')) {
        // 后台期间不启动播放但保留起播意图，回到前台后恢复
        overlayPausedVideoWasPlaying = true;
        return;
      }
      try {
        const playResult = video.play();
        if (playResult && typeof playResult.catch === 'function') {
          playResult.catch(err => {
            console.log('自动播放需要用户交互唤醒:', err?.message || err);
            isBuffering.value = false;
          });
        }
      } catch (err) {
        console.log('自动播放需要用户交互唤醒:', err?.message || err);
        isBuffering.value = false;
      }
    }

    // ================= 自动播放流（AI / 真人） =================

    function reloadFeedForAccountChange() {
      reservationListCache.clear();
      if (AUTO_FLOW_TABS.includes(currentTab.value)) {
        startAutoFlow(currentTab.value, { autoPlay: true, fresh: true });
        return;
      }
      if (viewMode.value !== 'catalog') return;
      if (['favorites', 'history', 'reservations', 'reservation-online'].includes(currentTab.value) || !submittedKeyword) {
        loadCatalog();
      }
    }

    function resetFlowState() {
      flowGeneration++;
      nextSeasonResolveSeq++;
      flowTab = '';
      flowPending = [];
      flowHistory = [];
      flowHistoryIndex = -1;
      flowSeenIds = new Set();
      flowNextPage = 1;
      flowHasMore = true;
      flowAllowSwiped = false;
      flowSwitchInFlight = false;
      flowTouchStart = null;
      flowBootLoading.value = false;
      flowBootError.value = '';
      flowExhausted.value = false;
      flowDetailOpen.value = false;
      flowSwitching.value = false;
      introExpanded.value = false;
      homePrefetchSeq++;
      homeBlobPrefetchSeq++;
      homeUpcomingFirstVids = [];
      homeBlobStartedKey = '';
      while (flowStepQueue.length) flowStepQueue.shift().resolve();
    }

    // ===== 无限流本地状态持久化：重新打开从上次的队列/当前剧/游标继续 =====
    const FLOW_STATE_KEY_PREFIX = 'hongguo_web_flow_state_v1';
    const FLOW_PROGRESS_TTL_MS = 10 * 60 * 1000;
    const LAST_FLOW_TAB_KEY = 'hongguo_web_last_flow_tab_v1';
    function currentFlowScope() {
      const id = account.value ? String(account.value.id || account.value.nickname || '') : '';
      return id.trim() || 'guest';
    }
    function flowStateStorageKey(tab, scope = currentFlowScope()) {
      return `${FLOW_STATE_KEY_PREFIX}:${scope}:${tab}`;
    }
    function persistFlowState() {
      if (!flowTab || !AUTO_FLOW_TABS.includes(flowTab) || !flowHistory.length) return;
      try {
        let history = flowHistory.slice();
        let index = flowHistoryIndex;
        const maxHistory = 80;
        if (history.length > maxHistory) {
          const start = Math.max(0, Math.min(index - 20, history.length - maxHistory));
          history = history.slice(start, start + maxHistory);
          index -= start;
        }
        if (!Number.isInteger(index) || index < 0) index = 0;
        if (index >= history.length) index = history.length - 1;
        const payload = {
          version: 1,
          savedAt: Date.now(),
          tab: flowTab,
          history,
          historyIndex: index,
          pending: flowPending.slice(0, 120),
          seenIds: [...flowSeenIds].slice(-1000),
          nextPage: flowNextPage,
          hasMore: flowHasMore,
          allowSwiped: flowAllowSwiped,
        };
        localStorage.setItem(flowStateStorageKey(flowTab), JSON.stringify(payload));
      } catch (_) {}
    }
    function restoreFlowState(tab) {
      try {
        const raw = localStorage.getItem(flowStateStorageKey(tab));
        if (!raw) return null;
        const parsed = JSON.parse(raw);
        const savedAt = Number(parsed?.savedAt) || 0;
        // 首页无限流（真人/AI/推荐）播放进度记录只保留 10 分钟，超时删除
        if (!savedAt || Date.now() - savedAt > FLOW_PROGRESS_TTL_MS) {
          localStorage.removeItem(flowStateStorageKey(tab));
          return null;
        }
        if (parsed.tab !== tab || !Array.isArray(parsed.history)) return null;
        const history = parsed.history.filter(item => item && item.series_id);
        if (!history.length) return null;
        let index = Number(parsed.historyIndex);
        if (!Number.isFinite(index)) index = 0;
        index = Math.max(0, Math.min(Math.floor(index), history.length - 1));
        const pending = Array.isArray(parsed.pending)
          ? parsed.pending.filter(item => item && item.series_id)
          : [];
        return {
          history,
          historyIndex: index,
          pending,
          seenIds: Array.isArray(parsed.seenIds) ? parsed.seenIds.map(String).filter(Boolean) : [],
          nextPage: Math.max(1, Number(parsed.nextPage) || 1),
          hasMore: parsed.hasMore !== false,
          allowSwiped: parsed.allowSwiped === true,
        };
      } catch (_) { return null; }
    }
    function clearFlowState(tab, scope = currentFlowScope()) {
      try { localStorage.removeItem(flowStateStorageKey(tab, scope)); } catch (_) {}
    }

    function enterFlowDetail(options = {}) {
      if (!autoFlowActive.value) return;
      flowDetailOpen.value = true;
      hideDetailChrome();
      cancelHomeFlowPrefetch();
      // 与手机端切到播放页一致：进入详情播放页时立即记录并上报一次历史（自动连播切入下一集时由切换逻辑记新一集）
      if (options?.recordHistory !== false) {
        const pos = Number(currentTime.value) || Number(pendingResumeSec) || 0;
        recordOpenedHistoryNow({ positionSec: pos, durationSec: 0 });
      }
      // 从首页进入详情页时，无论之前在首页是否已播放，都直接开始/继续播放当前集
      if (options?.autoPlay !== false && videoEl.value?.paused) attemptAutoplay(videoEl.value);
    }

    function toggleIntroExpanded() {
      introExpanded.value = !introExpanded.value;
    }
    function formatFlowIntro(text) {
      const raw = String(text || '').replace(/\r\n/g, '\n');
      if (!raw) return '';
      const lines = [];
      for (const line of raw.split('\n')) {
        if (!line) { lines.push(''); continue; }
        for (let i = 0; i < line.length; i += 15) lines.push(line.slice(i, i + 15));
      }
      return lines.join('\n');
    }

    function handlePlayerContextMenu(e) {
      if (!flowImmersive.value) return;
      e.preventDefault?.();
      enterFlowDetail();
    }

    function captureSearchOrigin() {
      if (viewMode.value === 'theater' && lastRequestedDrama) {
        return { kind: 'theater', tab: currentTab.value, drama: lastRequestedDrama };
      }
      return {
        kind: 'tab',
        tab: currentTab.value,
        rankingGroup: rankingGroup.value,
        rankingBoard: rankingBoard.value,
        rankingGender: rankingGender.value,
        reservationOnline: reservationOnline.value,
        filterSelections: { ...(filterSelections.value || {}) },
      };
    }

    function handleRankingPersonClick(person) {
      if (!person) return;
      if (person.kind === 'character' || isCharacterRanking.value) {
        const name = String(person.name || '').trim();
        if (!name) return;
        searchReturnState = null;
        characterSearchReturn = {
          tab: currentTab.value || 'rankings',
          group: rankingGroup.value,
          board: rankingBoard.value,
          gender: rankingGender.value,
        };
        searchKeyword.value = name;
        return handleSearch({ keepCharacterReturn: true });
      }
      return openActorDetail(person);
    }

    let lastMouseBackAt = 0;
    let lastMouseNavButton = 0;
    const mouseForwardStack = [];
    const MOUSE_FORWARD_LIMIT = 20;

    function captureSearchMouseSnapshot() {
      return {
        kind: 'search',
        searchKeyword: searchKeyword.value,
        submittedKeyword,
        searchReturnState: searchReturnState ? { ...searchReturnState } : null,
        characterSearchReturn: characterSearchReturn ? { ...characterSearchReturn } : null,
        scrollY: Number(window.scrollY) || 0,
      };
    }

    function captureTheaterMouseSnapshot() {
      if (autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value)) {
        return flowDetailOpen.value ? { kind: 'flow-detail', tab: currentTab.value } : null;
      }
      const drama = lastRequestedDrama
        ? { ...lastRequestedDrama }
        : (activeSeries.value ? { ...activeSeries.value } : null);
      return drama ? { kind: 'theater', tab: currentTab.value, drama } : null;
    }

    function pushMouseForwardSnapshot(snapshot) {
      if (!snapshot) return;
      mouseForwardStack.push(snapshot);
      if (mouseForwardStack.length > MOUSE_FORWARD_LIMIT) mouseForwardStack.shift();
    }

    async function restoreMouseForwardSnapshot(snapshot) {
      if (!snapshot) return;
      if (snapshot.kind === 'flow-detail') {
        if (autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value)) enterFlowDetail();
        return;
      }
      if (snapshot.kind === 'theater' && snapshot.drama) {
        if (snapshot.tab && currentTab.value !== snapshot.tab) currentTab.value = snapshot.tab;
        await openTheater(snapshot.drama, { keepMouseForward: true });
        return;
      }
      if (snapshot.kind === 'search') {
        if (viewMode.value === 'theater') leaveTheater();
        currentTab.value = 'search';
        searchKeyword.value = snapshot.searchKeyword || '';
        submittedKeyword = snapshot.submittedKeyword || '';
        searchReturnState = snapshot.searchReturnState || null;
        characterSearchReturn = snapshot.characterSearchReturn || null;
        currentPage.value = 1;
        catalogError.value = null;
        resetFlowState();
        cancelHomeFlowPrefetch();
        await loadCatalog();
        nextTick(() => window.scrollTo?.(0, snapshot.scrollY || 0));
      }
    }

    async function handleGlobalMouseBack(e) {
      const button = e?.button;
      if (button !== 3 && button !== 4) return;
      const now = Date.now();
      if (button === lastMouseNavButton && now - lastMouseBackAt < 450) {
        e.preventDefault?.();
        e.stopPropagation?.();
        return;
      }
      // 鼠标侧键前进：恢复上一次返回前的页面状态
      if (button === 4) {
        if (!mouseForwardStack.length) return;
        const snapshot = mouseForwardStack.pop();
        lastMouseBackAt = now;
        lastMouseNavButton = button;
        e.preventDefault?.();
        e.stopPropagation?.();
        await restoreMouseForwardSnapshot(snapshot);
        return;
      }
      // 从角色榜点击角色进入搜索后，侧键返回角色榜原位置
      if (viewMode.value === 'catalog' && currentTab.value === 'search' && characterSearchReturn) {
        const origin = characterSearchReturn;
        pushMouseForwardSnapshot(captureSearchMouseSnapshot());
        characterSearchReturn = null;
        lastMouseBackAt = now;
        lastMouseNavButton = button;
        e.preventDefault?.();
        e.stopPropagation?.();
        rankingGroup.value = origin.group || rankingGroup.value;
        rankingBoard.value = origin.board || rankingBoard.value;
        rankingGender.value = origin.gender || '';
        switchTab(origin.tab || 'rankings', { keepMouseForward: true });
        return;
      }
      // 普通搜索结果页：侧键返回发起搜索前的页面 / 详情播放页
      if (viewMode.value === 'catalog' && currentTab.value === 'search' && searchReturnState) {
        const origin = searchReturnState;
        pushMouseForwardSnapshot(captureSearchMouseSnapshot());
        searchReturnState = null;
        lastMouseBackAt = now;
        lastMouseNavButton = button;
        e.preventDefault?.();
        e.stopPropagation?.();
        searchKeyword.value = '';
        submittedKeyword = '';
        if (origin.kind === 'theater' && origin.drama) {
          if (origin.tab) currentTab.value = origin.tab;
          openTheater(origin.drama, { keepMouseForward: true });
          return;
        }
        if (origin.tab) currentTab.value = origin.tab;
        if (origin.rankingGroup) rankingGroup.value = origin.rankingGroup;
        if (origin.rankingBoard) rankingBoard.value = origin.rankingBoard;
        if (origin.rankingGender !== undefined) rankingGender.value = origin.rankingGender;
        if (origin.reservationOnline !== undefined) reservationOnline.value = origin.reservationOnline;
        if (origin.filterSelections) filterSelections.value = origin.filterSelections;
        switchTab(origin.tab || 'recommend', { keepMouseForward: true });
        return;
      }
      if (viewMode.value !== 'theater') return;
      // 首页自动播放流沉浸态本身没有“详情页”可回退；详情页（含海报墙/搜索/预约进入）才响应侧键返回
      const inHomeFlowImmersive = autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value) && !flowDetailOpen.value;
      if (inHomeFlowImmersive) return;
      if (showDramaDetailModal.value || showSeasonsModal.value || showAccountModal.value || showDeviceModal.value ||
          showShortcutsModal.value || showAboutModal.value || activeActor.value) return;
      pushMouseForwardSnapshot(captureTheaterMouseSnapshot());
      lastMouseBackAt = now;
      lastMouseNavButton = button;
      e.preventDefault?.();
      e.stopPropagation?.();
      releaseRightHold();
      closeTheater();
    }

    async function appendFlowPage(gen, allowSwiped = false) {
      if (!flowHasMore || !flowTab) return false;
      const requestPage = async (page) => {
        const response = await fetch(`/api/catalog?category=${encodeURIComponent(flowTab)}&page=${page}`, { headers: accountAuthHeaders() });
        const data = await response.json().catch(() => ({}));
        if (!response.ok || data?.error || data?.success === false) {
          throw new Error(data?.error || `加载失败 (${response.status})`);
        }
        return data;
      };
      let page = flowNextPage;
      let data;
      try {
        data = await requestPage(page);
      } catch (err) {
        const msg = String(err?.message || '');
        // 服务端会话过期/重启/游标丢失：从第 1 页重建会话，已展示集合继续用于去重
        if (page > 1 && /分页记录已失效|重新加载第 1 页|推荐已刷新|重新获取|游标|尚未翻到该页|请从当前页继续/.test(msg)) {
          page = 1;
          data = await requestPage(1);
        } else {
          throw err;
        }
      }
      if (gen !== flowGeneration) return false;
      flowNextPage = page + 1;
      flowHasMore = !!data?.hasMore;
      const results = Array.isArray(data?.results) ? data.results : [];
      if (!results.length) flowHasMore = false;
      for (const item of results) {
        const id = item?.series_id ? String(item.series_id) : '';
        if (!id || flowSeenIds.has(id)) continue;
        if (!allowSwiped && !flowAllowSwiped && isSeriesSwiped(id)) continue;
        flowSeenIds.add(id);
        flowPending.push(item);
      }
      persistFlowState();
      return flowPending.length > 0;
    }

    async function openAdjacentSeriesInDetail(direction) {
      if (!autoFlowActive.value || !AUTO_FLOW_TABS.includes(currentTab.value)) return false;
      // 上一部详情/分集还没返回时先不连续跨部，避免误跳过整部
      if (loadingSeries.value && activeEpisodes.value.length === 0) return false;
      if (direction < 0) {
        if (flowHistoryIndex <= 0) return false;
        const prev = flowHistory[flowHistoryIndex - 1];
        if (!prev) return false;
        flowHistoryIndex -= 1;
        flowSwitching.value = true;
        persistFlowState();
        // 不等待加载完成；上一部若无播放记录则停在最后一集，有记录则恢复记录集数
        openTheater(prev, { autoFlow: true, autoPlay: true, fallbackTarget: 'last' });
        return true;
      }
      const gen = flowGeneration;
      let next = null;
      if (flowHistoryIndex >= 0 && flowHistoryIndex < flowHistory.length - 1) {
        flowHistoryIndex += 1;
        next = flowHistory[flowHistoryIndex];
      } else {
        next = takeNextFlowCandidateSync();
        if (!next) {
          next = await takeNextFlowCandidate(gen);
          if (gen !== flowGeneration) return false;
        }
        if (!next) return false;
        const currentId = activeSeries.value?.series_id ? String(activeSeries.value.series_id) : '';
        if (currentId) markSeriesSwiped(currentId);
        flowHistory.push(next);
        flowHistoryIndex = flowHistory.length - 1;
      }
      flowSwitching.value = true;
      persistFlowState();
      // 下一部若没有播放记录则停在第 1 集；有记录则恢复记录集数；不等待视频加载
      openTheater(next, { autoFlow: true, autoPlay: true });
      return true;
    }

    function takeNextFlowCandidateSync() {
      while (flowPending.length) {
        const item = flowPending.shift();
        const id = item?.series_id ? String(item.series_id) : '';
        if (!id) continue;
        if (!flowAllowSwiped && isSeriesSwiped(id)) continue;
        return item;
      }
      return null;
    }

    async function takeNextFlowCandidate(gen) {
      let guard = 0;
      let restarts = 0;
      while (guard++ < 120) {
        const item = takeNextFlowCandidateSync();
        if (item) return item;
        if (!flowHasMore || flowNextPage > 100) {
          if (restarts >= 2) return null;
          restarts++;
          if (restarts >= 2) flowAllowSwiped = true;
          flowNextPage = 1;
          flowHasMore = true;
          flowSeenIds.clear();
          continue;
        }
        await appendFlowPage(gen);
        if (gen !== flowGeneration) return null;
      }
      return null;
    }

    function normalizedEpisodes(list) {
      return (Array.isArray(list) ? list : []).map((ep, index) => ({
        ...ep,
        vid: String(ep?.vid || ''),
        vid_index: Number(ep?.vid_index) > 0 ? Number(ep.vid_index) : index + 1,
      })).filter(ep => Boolean(ep.vid));
    }

    function firstEpisodeVid(detail) {
      const episodes = Array.isArray(detail?.episodes) ? detail.episodes : [];
      const first = episodes.find(ep => Number(ep?.vid_index) === 1) || episodes[0];
      return first?.vid ? String(first.vid) : '';
    }

    function getSeriesDetailForPrefetch(drama) {
      const id = drama?.series_id ? String(drama.series_id) : '';
      if (!id) return Promise.resolve(null);
      // 推荐流卡片已自带分集列表时直接使用，不再等待 /api/series 详情接口
      if (Array.isArray(drama?.episodes) && drama.episodes.length) return Promise.resolve(drama);
      if (seriesDetailPrefetch.has(id)) return Promise.resolve(seriesDetailPrefetch.get(id));
      if (seriesDetailPrefetching.has(id)) return seriesDetailPrefetching.get(id);
      const task = fetch(`/api/series/${encodeURIComponent(id)}`, { headers: accountAuthHeaders() })
        .then(res => (res.ok ? res.json() : null))
        .then(detail => {
          if (!detail || !Array.isArray(detail.episodes) || detail.episodes.length === 0) return null;
          seriesDetailPrefetch.set(id, detail);
          while (seriesDetailPrefetch.size > 10) {
            seriesDetailPrefetch.delete(seriesDetailPrefetch.keys().next().value);
          }
          return detail;
        })
        .catch(() => null)
        .finally(() => { seriesDetailPrefetching.delete(id); });
      seriesDetailPrefetching.set(id, task);
      return task;
    }

    function cancelHomeFlowPrefetch() {
      homePrefetchSeq++;
      homeBlobPrefetchSeq++;
      homeBlobAbort?.abort();
      homeBlobAbort = null;
      homeBlobStartedKey = '';
      if (!homePrefetchActive) return;
      homePrefetchActive = false;
      fetch('/api/prefetch-home', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ vids: [] })
      }).catch(() => {});
    }

    function revokeHomeEpisodeBlobs() {
      homeBlobPrefetchSeq++;
      homeBlobAbort?.abort();
      homeBlobAbort = null;
      for (const url of homeEpisodeBlobUrls.values()) {
        try { URL.revokeObjectURL(url); } catch {}
      }
      homeEpisodeBlobUrls.clear();
      homeEpisodeBlobLoading.clear();
      homeUpcomingFirstVids = [];
      homeBlobStartedKey = '';
    }

    async function bufferHomeFirstEpisode(vid, seq, signal = null) {
      const id = String(vid || '');
      if (!id || homeEpisodeBlobUrls.has(id) || homeEpisodeBlobLoading.has(id)) return;
      if (typeof fetch !== 'function' || typeof Blob === 'undefined' || typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') return;
      homeEpisodeBlobLoading.add(id);
      try {
        const queryParams = ['blob=1'];
        if (!hevcSupported.value) queryParams.push('hevc=0');
        if (videoQuality.value !== 'auto') queryParams.push(`quality=${encodeURIComponent(videoQuality.value)}`);
        const query = `?${queryParams.join('&')}`;
        const res = await fetch(`/api/stream/${encodeURIComponent(id)}${query}`, signal ? { signal } : undefined);
        if (!res || !res.ok || typeof res.blob !== 'function') return;
        const type = String(res.headers?.get?.('content-type') || '');
        if (!type.includes('video/mp4')) return;
        const blob = await res.blob();
        if (seq !== homeBlobPrefetchSeq || !blob || !blob.size || blob.size > 80 * 1024 * 1024) return;
        const url = URL.createObjectURL(blob);
        while (homeEpisodeBlobUrls.size >= 4) {
          const [oldVid, oldUrl] = homeEpisodeBlobUrls.entries().next().value;
          homeEpisodeBlobUrls.delete(oldVid);
          try { URL.revokeObjectURL(oldUrl); } catch {}
        }
        homeEpisodeBlobUrls.set(id, url);
      } catch {} finally {
        homeEpisodeBlobLoading.delete(id);
      }
    }

    function startHomeBlobPrefetch() {
      if (!AUTO_FLOW_TABS.includes(currentTab.value) || !autoFlowActive.value || flowDetailOpen.value) return;
      const vids = homeUpcomingFirstVids.filter(Boolean);
      if (!vids.length) return;
      const key = vids.join(',');
      if (homeBlobStartedKey === key) return;
      homeBlobStartedKey = key;
      homeBlobAbort?.abort();
      const controller = typeof AbortController !== 'undefined'
        ? new AbortController()
        : { signal: null, abort() {} };
      homeBlobAbort = controller;
      const seq = ++homeBlobPrefetchSeq;
      (async () => {
        // 短暂让出当前视频首帧加载，随后用 2 个并发 worker 预缓存后续各部第一集到浏览器内存
        await new Promise(resolve => setTimeout(resolve, 200));
        if (seq !== homeBlobPrefetchSeq || controller.signal?.aborted) return;
        let cursor = 0;
        const worker = async (startDelay = 0) => {
          if (startDelay > 0) {
            await new Promise(resolve => setTimeout(resolve, startDelay));
          }
          while (seq === homeBlobPrefetchSeq && !controller.signal?.aborted) {
            const index = cursor++;
            if (index >= vids.length) return;
            await bufferHomeFirstEpisode(vids[index], seq, controller.signal);
          }
        };
        // 第一部下一集优先独占带宽先下载，稍后再开第二个并发预取后续部
        await Promise.all([worker(0), worker(600)]);
      })();
    }

    async function scheduleHomeFlowPrefetch() {
      if (!AUTO_FLOW_TABS.includes(currentTab.value) || !autoFlowActive.value || flowDetailOpen.value) return;
      const seq = ++homePrefetchSeq;
      // 进入新的一部后，立即停止上一批尚未完成的浏览器 Blob 预取，避免占用带宽
      homeBlobPrefetchSeq++;
      homeBlobAbort?.abort();
      homeBlobAbort = null;
      homeBlobStartedKey = '';
      const gen = flowGeneration;
      const currentVid = firstEpisodeVid({ episodes: activeEpisodes.value });
      const currentId = activeSeries.value?.series_id ? String(activeSeries.value.series_id) : '';
      let fillGuard = 0;
      while (flowHistory.slice(flowHistoryIndex + 1).length + flowPending.length < HOME_FLOW_PREFETCH_UPCOMING &&
             flowHasMore && flowNextPage <= 100 && fillGuard < 5) {
        fillGuard++;
        await appendFlowPage(gen);
        if (seq !== homePrefetchSeq || gen !== flowGeneration) return;
      }
      const upcoming = [];
      const seen = new Set();
      const historyIds = new Set(flowHistory.slice(flowHistoryIndex + 1).map(item => String(item?.series_id || '')));
      const pool = [...flowHistory.slice(flowHistoryIndex + 1), ...flowPending];
      for (const item of pool) {
        const id = item?.series_id ? String(item.series_id) : '';
        if (!id || id === currentId || seen.has(id)) continue;
        if (!historyIds.has(id) && isSeriesSwiped(id)) continue;
        seen.add(id);
        upcoming.push(item);
        if (upcoming.length >= HOME_FLOW_PREFETCH_UPCOMING) break;
      }
      const details = await Promise.all(upcoming.map(item => getSeriesDetailForPrefetch(item)));
      if (seq !== homePrefetchSeq || gen !== flowGeneration) return;
      if (!autoFlowActive.value || flowDetailOpen.value || !AUTO_FLOW_TABS.includes(currentTab.value)) return;
      const vids = [];
      if (currentVid) vids.push(currentVid);
      for (const detail of details) {
        const vid = firstEpisodeVid(detail);
        if (vid) vids.push(vid);
      }
      const uniqueVids = [...new Set(vids)];
      if (!uniqueVids.length) return;
      homeUpcomingFirstVids = currentVid ? uniqueVids.filter(vid => vid !== currentVid) : uniqueVids.slice();
      homeBlobStartedKey = '';
      homePrefetchActive = true;
      fetch('/api/prefetch-home', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ vids: uniqueVids, quality: videoQuality.value, hevc: hevcSupported.value })
      }).catch(() => {});
      // 不管当前是否点过播放，都提前缓存后面几部的第一集，滑动下一部时直接命中本地 Blob
      startHomeBlobPrefetch();
    }

    async function startAutoFlow(tab = currentTab.value, { autoPlay = false, fresh = false } = {}) {
      if (!AUTO_FLOW_TABS.includes(tab)) return;
      resetFlowState();
      const gen = flowGeneration;
      flowTab = tab;
      autoFlowActive.value = false;
      flowBootLoading.value = true;
      flowBootError.value = '';
      viewMode.value = 'catalog';
      currentDramas.value = [];
      catalogScrollTop = 0;
      try {
        if (fresh) clearFlowState(tab);
        const saved = fresh ? null : restoreFlowState(tab);
        if (saved) {
          flowHistory = saved.history;
          flowHistoryIndex = saved.historyIndex;
          flowPending = saved.pending;
          flowSeenIds = new Set(saved.seenIds);
          flowNextPage = saved.nextPage;
          flowHasMore = saved.hasMore;
          flowAllowSwiped = saved.allowSwiped;
          const current = flowHistory[flowHistoryIndex];
          flowBootLoading.value = false;
          if (current) {
            persistFlowState();
            await openTheater(current, { autoFlow: true, autoPlay: !!autoPlay });
            return;
          }
        }
        const next = await takeNextFlowCandidate(gen);
        if (gen !== flowGeneration) return;
        if (!next) {
          flowBootLoading.value = false;
          flowExhausted.value = true;
          return;
        }
        flowHistory.push(next);
        flowHistoryIndex = 0;
        flowBootLoading.value = false;
        persistFlowState();
        // 初始打开/刷新默认先停在播放按钮；由用户点击切换标签/重试进入首页时直接自动播放
        await openTheater(next, { autoFlow: true, autoPlay: !!autoPlay });
      } catch (err) {
        if (gen !== flowGeneration) return;
        flowBootLoading.value = false;
        flowBootError.value = err?.message || '自动播放列表加载失败，请重试';
      }
    }

    function retryAutoFlow() {
      closeActorDetail();
      startAutoFlow(currentTab.value, { autoPlay: true });
    }

    function canFlowSwitchFromEvent(e) {
      if (!autoFlowActive.value || viewMode.value !== 'theater') return false;
      if (!AUTO_FLOW_TABS.includes(currentTab.value)) return false;
      if (isTextEditingTarget(e?.target)) return false;
      if (showDramaDetailModal.value || showSeasonsModal.value || showAccountModal.value || showDeviceModal.value ||
          showShortcutsModal.value || showAboutModal.value || showAppMenu.value || showSearchInput.value || activeActor.value) return false;
      if (e?.target?.closest?.('.theater-sidebar, .account-modal, .account-modal-overlay, .actor-modal-overlay, .modal-overlay, .app-header, .header-dropdown-menu, .player-controls, .danmaku-panel')) return false;
      return true;
    }

    async function performFlowSeriesStep(direction, gen, options = {}) {
      if (gen !== flowGeneration) return { stop: true };
      if (!autoFlowActive.value || viewMode.value !== 'theater' || !AUTO_FLOW_TABS.includes(currentTab.value)) return { stop: true };
      if (direction < 0) {
        if (flowHistoryIndex <= 0) {
          flowSwitching.value = false;
          showOSD('已经是本次自动播放的第一部');
          return { stop: false };
        }
        const target = flowHistory[flowHistoryIndex - 1];
        if (!target) return { stop: true };
        flowHistoryIndex -= 1;
        flowSwitching.value = true;
        persistFlowState();
        // 不等待详情/视频加载完成，连续滑动/按键可以继续切换；旧请求由 theaterRequest 自动作废
        openTheater(target, {
          autoFlow: true,
          skipPreviousProgressSave: options?.skipPreviousProgressSave === true,
          forceFirstEpisode: options?.forceFirstEpisode === true,
        });
        return { stop: false };
      }
      const currentId = activeSeries.value?.series_id ? String(activeSeries.value.series_id) : '';
      if (currentId) markSeriesSwiped(currentId);
      let next = null;
      if (flowHistoryIndex >= 0 && flowHistoryIndex < flowHistory.length - 1) {
        flowHistoryIndex += 1;
        next = flowHistory[flowHistoryIndex];
      } else {
        // 优先同步取出下一部；只有当前候选耗尽需要翻页时才异步等待
        next = takeNextFlowCandidateSync();
        if (!next) {
          next = await takeNextFlowCandidate(gen);
          if (gen !== flowGeneration) return { stop: true };
        }
        if (!next) {
          flowSwitching.value = false;
          notify('推荐加载失败，请稍后重试');
          return { stop: true };
        }
        flowHistory.push(next);
        flowHistoryIndex = flowHistory.length - 1;
      }
      flowSwitching.value = true;
      persistFlowState();
      // 不等待详情/视频加载完成，连续滑动/按键可以继续切换；旧请求由 theaterRequest 自动作废
      openTheater(next, {
        autoFlow: true,
        skipPreviousProgressSave: options?.skipPreviousProgressSave === true,
        forceFirstEpisode: options?.forceFirstEpisode === true,
      });
      return { stop: false };
    }

    async function drainFlowSeriesSteps() {
      try {
        while (flowStepQueue.length) {
          const item = flowStepQueue.shift();
          try {
            const result = await performFlowSeriesStep(item.direction, item.gen, item.options || {});
            if (result?.stop) {
              // 只取消同一代流程里剩余的排队，不影响切换标签后新一代的操作
              const kept = [];
              for (const queued of flowStepQueue) {
                if (queued.gen === item.gen) queued.resolve();
                else kept.push(queued);
              }
              flowStepQueue.length = 0;
              flowStepQueue.push(...kept);
            }
          } catch (err) {
            notify('切换短剧失败：' + (err?.message || '请稍后重试'));
            flowSwitching.value = false;
          }
          item.resolve();
        }
      } finally {
        flowDrainPromise = null;
        if (flowStepQueue.length) flowDrainPromise = drainFlowSeriesSteps();
      }
    }

    function enqueueFlowSeriesStep(direction, options = {}) {
      if (!autoFlowActive.value || viewMode.value !== 'theater' || !AUTO_FLOW_TABS.includes(currentTab.value)) return Promise.resolve();
      return new Promise(resolve => {
        flowStepQueue.push({ direction, resolve, gen: flowGeneration, options });
        // 连续操作只保留最近 12 步，避免极端情况下无限堆积
        if (flowStepQueue.length > 12) {
          const dropped = flowStepQueue.splice(0, flowStepQueue.length - 12);
          dropped.forEach(item => item.resolve());
        }
        if (!flowDrainPromise) flowDrainPromise = drainFlowSeriesSteps();
      });
    }

    function playNextSeriesFlow(options = {}) { return enqueueFlowSeriesStep(1, options); }
    function playPrevSeriesFlow(options = {}) { return enqueueFlowSeriesStep(-1, options); }

    function handleGlobalWheel(e) {
      handleFlowHomeUserActivity();
      closePlayerPopupsOutside(e?.target);
      const deltaY = Number(e.deltaY) || 0;
      // 鼠标悬浮在展开的音量条上滚动时调节音量，不触发切剧
      if (showVolumeSlider.value && e?.target?.closest?.('.volume-popup') && deltaY) {
        e.preventDefault?.();
        adjustVolumeFromWheel(deltaY);
        return;
      }
      if (showVolumeSlider.value && deltaY && !e?.target?.closest?.('.volume-popup')) {
        closeVolumePopup();
      }
      if (upcomingNextSeason.value && viewMode.value === 'theater') {
        if (Math.abs(deltaY) < 4) return;
        e.preventDefault?.();
        const now = Date.now();
        if (now < upcomingLayerNavLockUntil) return;
        upcomingLayerNavLockUntil = now + 300;
        // 弹窗是最后一集与下一部之间的中间层：继续向下滚进入下一部，向上滚返回当前部最后一集
        if (deltaY > 0) advancePastUpcomingNextSeason();
        else returnFromUpcomingNextSeasonToLastEpisode();
        return;
      }
      if (flowImmersive.value) {
        if (!canFlowSwitchFromEvent(e)) return;
        if (Math.abs(deltaY) < 4) return;
        e.preventDefault?.();
        const now = Date.now();
        if (now < flowWheelLockUntil) return;
        // 轻量节流防抖：连续滚轮/触控板不会因加载而卡住，也不会一次滑动连跳多部
        flowWheelLockUntil = now + 300;
        if (deltaY > 0) playNextSeriesFlow();
        else playPrevSeriesFlow();
        return;
      }
      handleDetailWheel(e);
    }

    function handleGlobalTouchStart(e) {
      handleFlowHomeUserActivity();
      closePlayerPopupsOutside(e?.target);
      flowTouchStart = null;
      const upcomingMode = Boolean(upcomingNextSeason.value) && viewMode.value === 'theater';
      const seriesMode = !upcomingMode && flowImmersive.value && canFlowSwitchFromEvent(e);
      const detailMode = !upcomingMode && !seriesMode && canDetailNavigateFromEvent(e);
      if (!upcomingMode && !seriesMode && !detailMode) return;
      const touch = e.touches?.[0];
      if (!touch) return;
      flowTouchStart = {
        x: Number(touch.clientX) || 0,
        y: Number(touch.clientY) || 0,
        at: Date.now(),
        mode: upcomingMode ? 'upcoming' : (seriesMode ? 'series' : 'detail')
      };
    }

    function handleGlobalTouchEnd(e) {
      const start = flowTouchStart;
      flowTouchStart = null;
      if (!start || viewMode.value !== 'theater') return;
      if (isTextEditingTarget(e?.target)) return;
      const touch = e.changedTouches?.[0];
      if (!touch) return;
      const dx = (Number(touch.clientX) || 0) - start.x;
      const dy = (Number(touch.clientY) || 0) - start.y;
      if (Math.abs(dy) < 56 || Math.abs(dy) < Math.abs(dx) * 1.2) return;
      if (Date.now() - start.at > 1200) return;
      if (start.mode === 'upcoming') {
        const now = Date.now();
        if (now < upcomingLayerNavLockUntil) return;
        upcomingLayerNavLockUntil = now + 300;
        if (dy < 0) advancePastUpcomingNextSeason();
        else returnFromUpcomingNextSeasonToLastEpisode();
        return;
      }
      if (start.mode === 'series') {
        if (dy < 0) playNextSeriesFlow();
        else playPrevSeriesFlow();
      } else {
        if (dy < 0) playNextDetailEpisode();
        else playPrevDetailEpisode();
      }
    }

    const LOCAL_SEARCH_HISTORY_KEY = 'hongguo_web_search_history_v1';
    function readLocalSearchHistory() {
      try {
        const parsed = JSON.parse(localStorage.getItem(LOCAL_SEARCH_HISTORY_KEY) || '[]');
        return Array.isArray(parsed) ? parsed.filter(x => typeof x === 'string').slice(0, 10) : [];
      } catch (_) { return []; }
    }
    function writeLocalSearchHistory(list) {
      try { localStorage.setItem(LOCAL_SEARCH_HISTORY_KEY, JSON.stringify(list)); } catch (_) {}
    }
    function loadSearchHistory() {
      const revision = searchHistoryRevision;
      searchHistoryQueue = searchHistoryQueue.then(async () => {
        const data = readLocalSearchHistory();
        if (revision === searchHistoryRevision && Array.isArray(data)) searchHistory.value = data;
      }).catch(() => {});
    }

    function updateSearchHistory(action, keyword = '') {
      if (action !== 'clear' && (!keyword || keyword.length > 200)) return;
      ++searchHistoryRevision;
      const rest = searchHistory.value.filter(item => item !== keyword);
      const next = action === 'clear' ? [] : action === 'add' ? [keyword, ...rest].slice(0, 10) : rest;
      searchHistory.value = next;
      writeLocalSearchHistory(next);
    }

    function selectSearchHistory(keyword) {
      searchKeyword.value = keyword;
      handleSearch();
    }

    function onSearchFocusOut(event) {
      if (!event.currentTarget.contains(event.relatedTarget)) showSearchHistory.value = false;
    }

    function toggleSearchInput() {
      showSearchInput.value = !showSearchInput.value;
      showAppMenu.value = false;
      if (showSearchInput.value) {
        nextTick(() => {
          const input = document.querySelector('.header-search-panel input');
          input?.focus?.();
        });
      } else {
        showSearchHistory.value = false;
      }
    }

    function closeSearchInput() {
      showSearchInput.value = false;
      showSearchHistory.value = false;
    }

    async function handleSearch(options = {}) {
      if (!searchKeyword.value.trim()) return;
      if (!options?.keepMouseForward) mouseForwardStack.length = 0;
      if (!options?.keepCharacterReturn) {
        characterSearchReturn = null;
        if (currentTab.value !== 'search') searchReturnState = captureSearchOrigin();
      }
      submittedKeyword = searchKeyword.value.trim();
      showSearchHistory.value = false;
      closeSearchInput();
      updateSearchHistory('add', submittedKeyword);
      if (flowTab && AUTO_FLOW_TABS.includes(flowTab)) persistFlowState();
      currentTab.value = 'search';
      currentPage.value = 1;
      catalogError.value = null;
      resetFlowState();
      cancelHomeFlowPrefetch();
      leaveTheater();
      return loadCatalog();
    }

    function quickSearch(tag) {
      searchKeyword.value = tag;
      handleSearch();
    }

    function openMineTab() {
      if (isMineTab.value) return;
      switchTab('history');
    }

    function switchMineTab(tab) {
      if (!['history', 'reservations', 'favorites'].includes(tab)) return;
      if (currentTab.value === tab) return;
      switchTab(tab);
    }

    function switchTab(tab, options = {}) {
      if (!options?.keepMouseForward) mouseForwardStack.length = 0;
      characterSearchReturn = null;
      searchReturnState = null;
      if (flowTab && AUTO_FLOW_TABS.includes(flowTab)) persistFlowState();
      currentTab.value = tab;
      if (AUTO_FLOW_TABS.includes(tab)) {
        try { localStorage.setItem(LAST_FLOW_TAB_KEY, tab); } catch (_) {}
      }
      catalogError.value = null;
      showBackToTop.value = false;
      leaveTheater();
      closeActorDetail();
      searchKeyword.value = '';
      submittedKeyword = '';
      if (tab === 'actors') {
        resetFlowState();
        cancelHomeFlowPrefetch();
        actorPage.value = 1;
        loadActorRankings();
      } else if (AUTO_FLOW_TABS.includes(tab)) {
        // AI / 真人标签不展示海报墙，直接按当前列表自动播放
        actorRankingRequestId++;
        loadingActors.value = false;
        currentPage.value = 1;
        startAutoFlow(tab, { autoPlay: true });
      } else {
        // 收藏 / 历史 / 搜索 / 榜单 / 筛选保留海报墙
        resetFlowState();
        cancelHomeFlowPrefetch();
        actorRankingRequestId++;
        loadingActors.value = false;
        currentPage.value = 1;
        if (tab === 'rankings' && !rankingGroups.value.length) {
          loadRankingMeta();
        } else {
          if (tab === 'rankings') loadRankingMeta();
          const reservationKey = reservationCacheKey(tab);
          if (reservationKey && restoreReservationCache(reservationKey)) {
            // 预约列表使用缓存立即展示，不自动重新请求
          } else {
            loadCatalog();
          }
        }
      }
    }

    function changePage(delta) {
      if (delta > 0) return loadMoreCatalog();
      return undefined;
    }

    function switchReservationOnline(online) {
      const next = !!online;
      if (reservationOnline.value === next) return;
      reservationOnline.value = next;
      currentPage.value = 1;
      const reservationKey = reservationCacheKey();
      if (reservationKey && restoreReservationCache(reservationKey)) {
        // 已缓存的预约列表直接展示，手动刷新时再请求
      } else {
        loadCatalog();
      }
    }

    function goHome() {
      switchTab('recommend');
    }

    // ================= 剧星榜（演员排行榜）逻辑 =================

    async function loadActorRankings() {
      const requestId = ++actorRankingRequestId;
      const targetPage = actorPage.value;
      const targetGender = actorGender.value;
      loadingActors.value = true;
      try {
        const query = targetGender && targetGender !== 'all'
          ? `/api/actors/ranking?page=${targetPage}&limit=20&gender=${targetGender}`
          : `/api/actors/ranking?page=${targetPage}`;
        const response = await fetch(query);
        const data = await response.json();

        // 校验请求新鲜度：若已被新请求取代、已切出剧星榜、当前展示页码或筛选性别已变更，丢弃旧响应
        if (requestId !== actorRankingRequestId || currentTab.value !== 'actors' || actorPage.value !== targetPage || actorGender.value !== targetGender) {
          return;
        }

        if (!response.ok || !data.success || !Array.isArray(data.actors)) {
          throw new Error(data.error || `加载剧星榜失败 (${response.status})`);
        }
        actors.value = data.actors;
        actorRankDate.value = data.rank_date || '';
        actorHasMore.value = !!data.has_more;
      } catch (err) {
        if (requestId !== actorRankingRequestId || currentTab.value !== 'actors' || actorPage.value !== targetPage || actorGender.value !== targetGender) {
          return;
        }
        console.error('加载剧星榜失败:', err);
        notify(err.message || '剧星榜加载失败，请重试');
        if (actorPage.value > 1) {
          // 若跨页或会话失效失败，安全返回第 1 页并刷新
          actorPage.value = 1;
          await loadActorRankings();
          return;
        }
        actors.value = [];
        actorHasMore.value = false;
      } finally {
        if (requestId === actorRankingRequestId) {
          loadingActors.value = false;
        }
      }
    }

    function switchActorGender(gender) {
      if (actorGender.value === gender) return;
      actorGender.value = gender;
      actorPage.value = 1;
      loadActorRankings();
    }

    function changeActorPage(delta) {
      actorPage.value = Math.max(1, actorPage.value + delta);
      loadActorRankings();
      window.scrollTo?.({ top: 0, behavior: 'smooth' });
    }

    let lastFocusedBeforeActorModal = null;

    async function openActorDetail(actor) {
      if (!actor || !actor.actor_id) return;
      lastFocusedBeforeActorModal = typeof document !== 'undefined' ? document.activeElement : null;
      const requestId = ++currentActorRequestId;
      const targetActorId = String(actor.actor_id);

      activeActor.value = actor;
      activeActorDetail.value = null;
      actorWorks.value = [];
      actorWorksOffset.value = 0;
      actorWorksTotal.value = 0;
      actorWorksHasMore.value = false;
      loadingActorWorks.value = true;
      loadingMoreWorks.value = false;
      actorWorksError.value = '';
      reportClientLog('INFO', `打开演员主页: ${actor.name} (actorId=${targetActorId})`);

      nextTick(() => {
        if (typeof document?.querySelector === 'function') {
          const modal = document.querySelector('.actor-modal');
          const closeBtn = document.querySelector('.modal-close-btn');
          (closeBtn || modal)?.focus?.();
        }
      });

      try {
        const [detailRes, worksRes] = await Promise.allSettled([
          fetch(`/api/actors/${encodeURIComponent(targetActorId)}`).then(async r => {
            const json = await r.json();
            if (!r.ok || !json.success) throw new Error(json.error || `获取演员详情失败 (${r.status})`);
            return json;
          }),
          fetch(`/api/actors/${encodeURIComponent(targetActorId)}/works?count=20&offset=0`).then(async r => {
            const json = await r.json();
            if (!r.ok || !json.success) throw new Error(json.error || `获取演员作品失败 (${r.status})`);
            return json;
          })
        ]);

        // 校验请求是否仍有效且仍属于当前打开的演员
        if (requestId !== currentActorRequestId || !activeActor.value || String(activeActor.value.actor_id) !== targetActorId) {
          return;
        }

        if (detailRes.status === 'fulfilled' && detailRes.value?.success) {
          activeActorDetail.value = detailRes.value.actor;
          if (detailRes.value.actor?.avatar && activeActor.value) {
            activeActor.value.avatar = detailRes.value.actor.avatar;
          }
        }

        if (worksRes.status === 'fulfilled' && worksRes.value?.success) {
          const worksData = worksRes.value;
          actorWorks.value = worksData.works || [];
          actorWorksTotal.value = Number(worksData.total_count) || actorWorks.value.length;
          actorWorksOffset.value = actorWorks.value.length;
          actorWorksHasMore.value = !!worksData.has_more && actorWorks.value.length < actorWorksTotal.value;
          actorWorksError.value = '';
        } else {
          const errReason = worksRes.status === 'rejected' ? worksRes.reason?.message : (worksRes.value?.error || '作品列表加载失败');
          actorWorksError.value = errReason || '获取演员作品失败';
          actorWorks.value = [];
          actorWorksHasMore.value = false;
        }
      } catch (err) {
        if (requestId === currentActorRequestId) {
          console.error('获取演员详情失败:', err);
          actorWorksError.value = err.message || '获取演员数据失败';
        }
      } finally {
        if (requestId === currentActorRequestId) {
          loadingActorWorks.value = false;
          nextTick(checkActorWorksAutoLoad);
        }
      }
    }

    function maybeLoadMoreActorWorks(container) {
      if (!activeActor.value || loadingActorWorks.value || loadingMoreWorks.value || !actorWorksHasMore.value) return;
      if (!container || typeof container.scrollHeight !== 'number') return;
      if ((Number(container.scrollTop) || 0) + (Number(container.clientHeight) || 0) >= container.scrollHeight - 160) {
        loadMoreActorWorks();
      }
    }

    function handleActorWorksScroll(event) {
      maybeLoadMoreActorWorks(event?.target);
    }

    function checkActorWorksAutoLoad() {
      if (typeof document === 'undefined' || typeof document.querySelector !== 'function') return;
      maybeLoadMoreActorWorks(document.querySelector('.actor-modal-body'));
    }

    async function loadMoreActorWorks() {
      if (!activeActor.value || loadingMoreWorks.value || !actorWorksHasMore.value) return;
      const requestId = currentActorRequestId;
      const targetActorId = String(activeActor.value.actor_id);
      const currentOffset = actorWorks.value.length;
      loadingMoreWorks.value = true;
      actorWorksError.value = '';

      try {
        const response = await fetch(`/api/actors/${encodeURIComponent(targetActorId)}/works?count=20&offset=${currentOffset}`);
        const data = await response.json();
        if (requestId !== currentActorRequestId || !activeActor.value || String(activeActor.value.actor_id) !== targetActorId) {
          return;
        }
        if (response.ok && data.success && Array.isArray(data.works)) {
          const existingIds = new Set(actorWorks.value.map(w => w.series_id));
          const newWorks = data.works.filter(w => !existingIds.has(w.series_id));
          actorWorks.value = [...actorWorks.value, ...newWorks];
          actorWorksTotal.value = Number(data.total_count) || actorWorks.value.length;
          actorWorksOffset.value = actorWorks.value.length;
          actorWorksHasMore.value = !!data.has_more && actorWorks.value.length < actorWorksTotal.value;
        } else {
          throw new Error(data.error || '加载更多作品失败');
        }
      } catch (err) {
        if (requestId === currentActorRequestId) {
          console.error('加载更多作品失败:', err);
          notify(err.message || '加载更多作品失败，请重试');
        }
      } finally {
        if (requestId === currentActorRequestId) {
          loadingMoreWorks.value = false;
          nextTick(checkActorWorksAutoLoad);
        }
      }
    }

    async function retryLoadActorWorks() {
      if (!activeActor.value) return;
      const requestId = ++currentActorRequestId;
      const targetActorId = String(activeActor.value.actor_id);
      loadingActorWorks.value = true;
      actorWorksError.value = '';

      try {
        const response = await fetch(`/api/actors/${encodeURIComponent(targetActorId)}/works?count=20&offset=0`);
        const data = await response.json();
        if (requestId !== currentActorRequestId || !activeActor.value || String(activeActor.value.actor_id) !== targetActorId) {
          return;
        }
        if (response.ok && data.success && Array.isArray(data.works)) {
          actorWorks.value = data.works;
          actorWorksTotal.value = Number(data.total_count) || actorWorks.value.length;
          actorWorksOffset.value = actorWorks.value.length;
          actorWorksHasMore.value = !!data.has_more && actorWorks.value.length < actorWorksTotal.value;
          actorWorksError.value = '';
        } else {
          throw new Error(data.error || '获取演员作品失败');
        }
      } catch (err) {
        if (requestId === currentActorRequestId) {
          actorWorksError.value = err.message || '获取演员作品失败，请重试';
        }
      } finally {
        if (requestId === currentActorRequestId) {
          loadingActorWorks.value = false;
          nextTick(checkActorWorksAutoLoad);
        }
      }
    }

    function closeActorDetail() {
      currentActorRequestId++;
      activeActor.value = null;
      activeActorDetail.value = null;
      actorWorks.value = [];
      actorWorksOffset.value = 0;
      actorWorksTotal.value = 0;
      actorWorksHasMore.value = false;
      actorWorksError.value = '';
      loadingActorWorks.value = false;
      loadingMoreWorks.value = false;
      if (lastFocusedBeforeActorModal && typeof lastFocusedBeforeActorModal.focus === 'function') {
        try { lastFocusedBeforeActorModal.focus(); } catch (_) {}
      }
      lastFocusedBeforeActorModal = null;
    }

    function onActorModalKeydown(e) {
      if (e.key === 'Escape') {
        e.stopPropagation();
        e.preventDefault();
        closeActorDetail();
        return;
      }
      if (e.key === 'Tab' && typeof document?.querySelector === 'function') {
        const modal = document.querySelector('.actor-modal');
        if (!modal) return;
        const focusables = Array.from(modal.querySelectorAll(
          'button:not([disabled]), [tabindex]:not([tabindex="-1"]), a[href], input:not([disabled])'
        )).filter(el => el.offsetParent !== null);
        if (focusables.length === 0) return;
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        if (e.shiftKey) {
          if (document.activeElement === first || !modal.contains(document.activeElement)) {
            e.preventDefault();
            last.focus();
          }
        } else {
          if (document.activeElement === last || !modal.contains(document.activeElement)) {
            e.preventDefault();
            first.focus();
          }
        }
      }
    }

    let lastFocusedBeforeDramaModal = null;

    function openDramaDetail() {
      if (!activeSeries.value) return;
      if (typeof document !== 'undefined') {
        lastFocusedBeforeDramaModal = document.activeElement;
      }
      showDramaDetailModal.value = true;
      if (typeof nextTick === 'function') {
        nextTick(() => {
          const closeBtn = document?.querySelector?.('.drama-modal .modal-close-btn');
          closeBtn?.focus?.();
        });
      }
    }

    function closeDramaDetail() {
      showDramaDetailModal.value = false;
      if (lastFocusedBeforeDramaModal && typeof lastFocusedBeforeDramaModal.focus === 'function') {
        try { lastFocusedBeforeDramaModal.focus(); } catch (_) {}
      }
      lastFocusedBeforeDramaModal = null;
    }

    function openActorFromDrama(actor) {
      if (!actor || !actor.actor_id) return;
      closeDramaDetail();
      openActorDetail({
        actor_id: actor.actor_id,
        name: actor.name,
        avatar: actor.avatar,
        score: ''
      });
    }

    function onDramaModalKeydown(e) {
      if (e.key === 'Escape') {
        e.stopPropagation();
        e.preventDefault();
        closeDramaDetail();
        return;
      }
      if (e.key === 'Tab' && typeof document?.querySelector === 'function') {
        const modal = document.querySelector('.drama-modal');
        if (!modal) return;
        const focusables = Array.from(modal.querySelectorAll(
          'button:not([disabled]), [tabindex]:not([tabindex="-1"]), a[href], input:not([disabled])'
        )).filter(el => el.offsetParent !== null);
        if (focusables.length === 0) return;
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        if (e.shiftKey) {
          if (document.activeElement === first || !modal.contains(document.activeElement)) {
            e.preventDefault();
            last.focus();
          }
        } else {
          if (document.activeElement === last || !modal.contains(document.activeElement)) {
            e.preventDefault();
            first.focus();
          }
        }
      }
    }

    function switchToRelatedActor(rel) {
      if (!rel || !rel.actor_id) return;
      openActorDetail({
        actor_id: rel.actor_id,
        name: rel.name,
        avatar: rel.avatar,
        intro: rel.intro,
        score: ''
      });
    }

    function playActorWork(work) {
      closeActorDetail();
      setRecommendTheaterQueue();
      return openTheater(work);
    }

    function getRankChangeClass(change) {
      if (!change) return 'same';
      if (change.type === 1) return 'up';
      if (change.type === 2) return 'down';
      return 'same';
    }

    function onAvatarError(e) {
      e.target.src = '/assets/app-icon.png';
    }

    async function copyToClipboard(text, successMsg) {
      if (!text) return false;
      try {
        if (typeof navigator !== 'undefined' && navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
          await navigator.clipboard.writeText(text);
        } else if (typeof document !== 'undefined' && typeof document.createElement === 'function' && document.body) {
          const el = document.createElement('textarea');
          el.value = text;
          el.style.position = 'fixed';
          el.style.opacity = '0';
          document.body.appendChild(el);
          el.select();
          if (typeof document.execCommand === 'function') {
            document.execCommand('copy');
          }
          document.body.removeChild(el);
        }
        notify(successMsg || '已复制到剪贴板');
        return true;
      } catch (err) {
        console.warn('复制失败:', err);
        notify('复制失败，请手动选中文本复制');
        return false;
      }
    }

    async function copyDramaTitle() {
      const title = activeSeries.value?.series_title || '';
      if (!title) return;
      const ok = await copyToClipboard(title, `已复制剧名: 《${title}》`);
      if (ok) {
        titleCopied.value = true;
        clearTimeout(titleCopiedTimer);
        titleCopiedTimer = setTimeout(() => { titleCopied.value = false; }, 2000);
      }
    }

    const CHINESE_NUMS = {
      '零': 0, '〇': 0,
      '一': 1, '壹': 1,
      '二': 2, '两': 2, '兩': 2, '贰': 2, '貳': 2,
      '三': 3, '叁': 3, '參': 3,
      '四': 4, '肆': 4,
      '五': 5, '伍': 5,
      '六': 6, '陆': 6, '陸': 6,
      '七': 7, '柒': 7,
      '八': 8, '捌': 8,
      '九': 9, '玖': 9,
      '十': 10, '拾': 10
    };

    const ROMAN_NUMS = {
      'I': 1, 'II': 2, 'III': 3, 'IV': 4, 'V': 5,
      'VI': 6, 'VII': 7, 'VIII': 8, 'IX': 9, 'X': 10
    };

    function isChineseTen(ch) {
      return ch === '十' || ch === '拾';
    }

    function parseChineseNumber(str) {
      if (!str) return null;
      str = String(str).normalize('NFKC').trim();
      if (!str) return null;
      if (/^\d+$/.test(str)) return parseInt(str, 10);
      const upper = str.toUpperCase();
      if (ROMAN_NUMS[upper] !== undefined) return ROMAN_NUMS[upper];
      if (str === '一百' || str === '壹百') return 100;
      if (str.length === 1 && CHINESE_NUMS[str] !== undefined) return CHINESE_NUMS[str];
      if (str.length === 2) {
        if (isChineseTen(str[0])) {
          const ones = CHINESE_NUMS[str[1]];
          if (ones !== undefined && ones > 0 && ones < 10) return 10 + ones;
          return null;
        }
        if (isChineseTen(str[1])) {
          const tens = CHINESE_NUMS[str[0]];
          if (tens !== undefined && tens > 0 && tens < 10) return tens * 10;
          return null;
        }
      }
      if (str.length === 3 && isChineseTen(str[1])) {
        const tens = CHINESE_NUMS[str[0]];
        const ones = CHINESE_NUMS[str[2]];
        if (tens !== undefined && tens > 0 && tens < 10 && ones !== undefined && ones > 0 && ones < 10) {
          return tens * 10 + ones;
        }
        return null;
      }
      return null;
    }

    function cleanBaseTitle(raw) {
      if (!raw || typeof raw !== 'string') return '';
      let text = raw.trim();
      if (text.startsWith('《') && text.endsWith('》') && !text.slice(1, -1).includes('》')) {
        text = text.slice(1, -1).trim();
      }
      return text.replace(/^[\s:：·_—–\-~～、,，.。]+|[\s:：·_—–\-~～、,，.。]+$/g, '').trim();
    }

    const CN_NUM_CHARS = '0-9０-９零〇一二两兩三四五六七八九十百壹贰貳叁參肆伍陆陸柒捌玖拾';
    const BRACKET_WRAPPER_RE = /^\s*[（(【\[［〔][^）)】\]］〕]+[）)】\]］〕]\s*$/;

    const TIER1_SUFFIX_RE = new RegExp(`[（(【\\[［〔\\s:：·_—–\\-~～、之]*第\\s*([${CN_NUM_CHARS}]+)\\s*(?:季|部|期|辑)[）)】\\]］〕\\s]*$`, 'i');
    const TIER1_PREFIX_BRACKET_RE = new RegExp(`^\\s*[（(【\\[［〔]\\s*第\\s*([${CN_NUM_CHARS}]+)\\s*(?:季|部|期|辑)\\s*[）)】\\]］〕][\\s:：·_—–\\-~～、之]*`, 'i');
    const TIER1_PREFIX_RE = new RegExp(`^\\s*第\\s*([${CN_NUM_CHARS}]+)\\s*(?:季(?!度)|部(?![队长门落分署属下位件])|期(?![间末中初限望待刊货])|辑)[\\s:：·_—–\\-~～、之]*`, 'i');

    const TIER2_SUFFIX_RE = /[（(【\[［〔\s:：·_—–\-]*(?<![a-zA-Z])(?:Season|S)\s*([0-9０-９]+)[）)】\]］〕\s]*$/i;
    const TIER2_PREFIX_BRACKET_RE = /^\s*[（(【\[［〔]\s*(?:Season|S)\s*([0-9０-９]+)\s*[）)】\]］〕][\s:：·_—–\-~～、之]*/i;
    const TIER2_PREFIX_RE = /^\s*(?:Season|S)\s*([0-9０-９]+)(?![a-zA-Z0-9０-９])[\s:：·_—–\-~～、之]*/i;

    const TIER3_PATTERNS = [
      new RegExp(`[（(【\\[［〔]\\s*第?\\s*([${CN_NUM_CHARS}]+)\\s*(?:季|部|期|辑)\\s*[）)】\\]］〕]`, 'i'),
      /[（(【\[［〔]\s*(?:Season|S)\s*([0-9０-９]+)\s*[）)】\]］〕]/i,
      new RegExp(`第\\s*([${CN_NUM_CHARS}]+)\\s*(?:季(?!度)|部(?![队长门落分署属下位件])|期(?![间末中初限望待刊货])|辑)`, 'i'),
      /(?<![a-zA-Z])(?:Season|S)\s*([0-9０-９]+)(?![a-zA-Z0-9０-９])/i
    ];

    const TIER4_SUFFIX_RE = new RegExp(`[（(【\\[［〔\\s:：·_—–\\-~～、]*([${CN_NUM_CHARS}]+)\\s*(?:季|部|期|辑)[）)】\\]］〕\\s]*$`, 'i');
    const TIER4_PREFIX_BRACKET_RE = new RegExp(`^\\s*[（(【\\[［〔]\\s*([${CN_NUM_CHARS}]+)\\s*(?:季|部|期|辑)\\s*[）)】\\]］〕][\\s:：·_—–\\-~～、之]*`, 'i');
    const TIER4_PREFIX_SEP_RE = new RegExp(`^\\s*([${CN_NUM_CHARS}]+)\\s*(?:季|部|期|辑)[\\s:：·_—–\\-~～、]+之?`, 'i');
    const TIER4_PREFIX_ARABIC_RE = /^\s*([1-9１-９][0-9０-９]?)\s*季(?!度)[\s:：·_—–\-~～、之]*/;

    const TIER5_BRACKET_RE = new RegExp(`[（(【\\[［〔]\\s*([${CN_NUM_CHARS}ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ]+)\\s*[）)】\\]］〕]\\s*$`);
    const TIER5_UNICODE_ROMAN_RE = /[\s:：·_—–\-]*([ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ])\s*$/;
    const TIER5_ASCII_ROMAN_RE = /(?<![a-zA-Z0-9])[\s:：·_—–\-]*(II|III|IV|VI|VII|VIII|IX)\s*$/;
    const TIER5_BARE_DIGIT_RE = /(?<![a-zA-Z0-9０-９.。])[\s:：·_—–\-]*([1-9１-９])\s*$/;
    const TIER5_MID_DIGIT_RE = /^(.{2,}?)(?<![a-zA-Z0-9０-９.。])[\s]*([1-9１-９])\s*[:：·—–\-]\s*(.+)$/;

    function makeSeasonResult(base, num) {
      if (num && num > 0 && num <= 100 && base) {
        return { baseTitle: base, seasonNum: num, seasonLabel: `第${num}季`, isExplicit: true };
      }
      return null;
    }

    function parseSeasonInfo(rawTitle) {
      if (!rawTitle || typeof rawTitle !== 'string') {
        return { baseTitle: '', seasonNum: 1, seasonLabel: '第1季', isExplicit: false };
      }
      const title = rawTitle.trim();

      // Tier 1: Explicit 第<num><季|部|期|辑> at suffix or prefix
      let match = title.match(TIER1_SUFFIX_RE);
      if (match) {
        const res = makeSeasonResult(cleanBaseTitle(title.slice(0, match.index)), parseChineseNumber(match[1]));
        if (res) return res;
      }
      for (const re of [TIER1_PREFIX_BRACKET_RE, TIER1_PREFIX_RE]) {
        match = title.match(re);
        if (match) {
          const res = makeSeasonResult(cleanBaseTitle(title.slice(match[0].length)), parseChineseNumber(match[1]));
          if (res) return res;
        }
      }

      // Tier 2: Explicit Season <num> / S<num> at suffix or prefix
      match = title.match(TIER2_SUFFIX_RE);
      if (match) {
        const res = makeSeasonResult(cleanBaseTitle(title.slice(0, match.index)), parseChineseNumber(match[1]));
        if (res) return res;
      }
      for (const re of [TIER2_PREFIX_BRACKET_RE, TIER2_PREFIX_RE]) {
        match = title.match(re);
        if (match) {
          const res = makeSeasonResult(cleanBaseTitle(title.slice(match[0].length)), parseChineseNumber(match[1]));
          if (res) return res;
        }
      }

      // Tier 3: Explicit season marker in the middle of the title
      for (const re of TIER3_PATTERNS) {
        match = title.match(re);
        if (match) {
          const num = parseChineseNumber(match[1]);
          const before = title.slice(0, match.index);
          const after = title.slice(match.index + match[0].length);
          const beforeClean = cleanBaseTitle(before.replace(/之+$/, ''));
          const afterClean = cleanBaseTitle(after.replace(/^之+/, ''));
          const base = BRACKET_WRAPPER_RE.test(before) && afterClean
            ? afterClean
            : (beforeClean || afterClean);
          const res = makeSeasonResult(base, num);
          if (res) return res;
        }
      }

      // Tier 4: Unit without 第 (<num><季|部|期|辑>) at suffix or guarded prefix
      match = title.match(TIER4_SUFFIX_RE);
      if (match) {
        const rawBefore = title.slice(0, match.index);
        if (!/第\s*$/.test(rawBefore)) {
          const res = makeSeasonResult(cleanBaseTitle(rawBefore), parseChineseNumber(match[1]));
          if (res) return res;
        }
      }
      for (const re of [TIER4_PREFIX_BRACKET_RE, TIER4_PREFIX_SEP_RE, TIER4_PREFIX_ARABIC_RE]) {
        match = title.match(re);
        if (match) {
          const res = makeSeasonResult(cleanBaseTitle(title.slice(match[0].length)), parseChineseNumber(match[1]));
          if (res) return res;
        }
      }

      // Tier 5: Bracketed number / Roman numeral / bare single digit 1..9
      match = title.match(TIER5_BRACKET_RE);
      if (match && !/^[0０]/.test(match[1])) {
        const num = parseChineseNumber(match[1]);
        if (num && num >= 1 && num <= 99) {
          const res = makeSeasonResult(cleanBaseTitle(title.slice(0, match.index)), num);
          if (res) return res;
        }
      }
      for (const re of [TIER5_UNICODE_ROMAN_RE, TIER5_ASCII_ROMAN_RE, TIER5_BARE_DIGIT_RE]) {
        match = title.match(re);
        if (match) {
          const base = cleanBaseTitle(title.slice(0, match.index));
          if (base.length >= 2) {
            const res = makeSeasonResult(base, parseChineseNumber(match[1]));
            if (res) return res;
          }
        }
      }
      match = title.match(TIER5_MID_DIGIT_RE);
      if (match) {
        const base = cleanBaseTitle(match[1]);
        if (base.length >= 2) {
          const res = makeSeasonResult(base, parseChineseNumber(match[2]));
          if (res) return res;
        }
      }

      const cleaned = cleanBaseTitle(title) || title;
      return { baseTitle: cleaned, seasonNum: 1, seasonLabel: '第1季', isExplicit: false };
    }

    function normalizeBaseTitle(title) {
      return (title || '')
        .normalize('NFKC')
        .trim()
        .toLowerCase()
        .replace(/[《》]/g, '')
        .replace(/[—–]/g, '-')
        .replace(/[：:]/g, ':')
        .replace(/[，,]/g, ',')
        .replace(/[！!]/g, '!')
        .replace(/[？?]/g, '')
        .replace(/[“”"']/g, '')
        .replace(/\s+/g, '');
    }

    // 自动连播完当前季最后一集时，优先找同一系列的下一季；找不到再切列表里的下一部作品。
    // 季号/同系列判断完全按官方相关作品接口返回的 season_index、tag_info.text，不再从剧名猜。
    async function fetchRelatedSeasonMeta(series) {
      const currentId = String(series?.series_id || '');
      if (!currentId) return null;
      try {
        const res = await fetch(`/api/series/${encodeURIComponent(currentId)}/related`, { headers: accountAuthHeaders() }).then(r => r.json());
        if (!res || res.success === false || !Array.isArray(res.results)) return null;
        const currentSeason = Number(res.current_season_index) > 0 ? Number(res.current_season_index) : 0;
        const currentLabel = res.current_season_label || (currentSeason > 0 ? `第${currentSeason}季` : '');
        return { res, currentSeason, currentLabel };
      } catch {
        return null;
      }
    }

    async function fetchNextSeasonSeries(series) {
      const currentId = String(series?.series_id || '');
      if (!currentId) return null;
      const meta = await fetchRelatedSeasonMeta(series);
      if (!meta || !(meta.currentSeason > 0)) return null;
      const candidates = meta.res.results
        .filter(item => {
          const id = String(item?.series_id || '');
          if (!id || id === currentId || item?.upcoming) return false;
          if (item?.is_same_series !== true) return false;
          const season = Number(item?.season_index) > 0 ? Number(item.season_index) : 0;
          return season > meta.currentSeason;
        })
        .sort((a, b) => Number(a.season_index) - Number(b.season_index));
      const chosen = candidates[0];
      if (!chosen) return null;
      const total = Number(chosen.total || chosen.episode_count) || 0;
      return {
        series_id: String(chosen.series_id),
        series_title: chosen.series_title || '',
        cover: chosen.cover || '',
        total,
        episode_count: total,
        description: chosen.description || '',
        tags: Array.isArray(chosen.tags) ? chosen.tags : [],
        social_info: chosen.social_info || null,
        season_index: Number(chosen.season_index) || 0,
        season_label: chosen.season_label || '',
        source: 'season'
      };
    }

    async function fetchUpcomingNextSeason(series) {
      const currentId = String(series?.series_id || '');
      if (!currentId) return null;
      const meta = await fetchRelatedSeasonMeta(series);
      if (!meta || !(meta.currentSeason > 0)) return null;
      const upcomingCandidates = meta.res.results
        .filter(item => {
          const id = String(item?.series_id || '');
          if (!id || id === currentId || !item?.upcoming) return false;
          if (item?.is_same_series !== true) return false;
          const season = Number(item?.season_index) > 0 ? Number(item.season_index) : 0;
          return season > meta.currentSeason;
        })
        .sort((a, b) => Number(a.season_index) - Number(b.season_index));
      const chosen = upcomingCandidates[0];
      if (!chosen) return null;
      const chosenSeason = Number(chosen.season_index) > 0 ? Number(chosen.season_index) : 0;
      // 同一季如果已有可播放条目，交给已上线下一季逻辑处理
      const hasOnline = meta.res.results.some(item => {
        if (item?.upcoming || item?.is_same_series !== true) return false;
        return (Number(item?.season_index) || 0) === chosenSeason;
      });
      if (hasOnline) return null;
      let publishAt = 0;
      try {
        const scheduleRes = await fetch(`/api/series/${encodeURIComponent(chosen.series_id)}/schedule`, { headers: accountAuthHeaders() }).then(r => r.json());
        publishAt = Number(scheduleRes?.publish_at) || 0;
      } catch {}
      return {
        series_id: String(chosen.series_id),
        series_title: chosen.series_title || '',
        cover: chosen.cover || '',
        season_label: chosen.season_label || (chosenSeason > 0 ? `第${chosenSeason}季` : ''),
        publish_at: publishAt,
        reserved_count_text: chosen.reserved_count_text || '',
      };
    }

    async function playNextSeasonOrSeriesFlow(options = {}) {
      const seq = ++nextSeasonResolveSeq;
      const current = activeSeries.value ? { ...activeSeries.value } : null;
      const currentId = String(current?.series_id || '');
      if (!currentId) {
        if (options.fallbackSeries) playNextSeriesFlow();
        else if (options.randomFallback) playRandomSeries();
        return;
      }
      const nextSeason = await fetchNextSeasonSeries(current);
      if (seq !== nextSeasonResolveSeq) return;
      if (viewMode.value !== 'theater') return;
      if (String(activeSeries.value?.series_id || '') !== currentId) return;
      if (nextSeason) {
        const keepAutoFlow = autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value);
        if (keepAutoFlow) flowSwitching.value = true;
        openTheater(nextSeason, {
          autoFlow: keepAutoFlow,
          autoPlay: true,
          forceFirstEpisode: true,
          skipPreviousProgressSave: options.skipPreviousProgressSave === true,
        });
        return;
      }
      // 下一季未上线：只有已登录账户才在播放页展示下一季卡片；未登录保持原有续播逻辑
      const upcoming = account.value ? await fetchUpcomingNextSeason(current) : null;
      if (seq !== nextSeasonResolveSeq) return;
      if (viewMode.value !== 'theater') return;
      if (String(activeSeries.value?.series_id || '') !== currentId) return;
      if (upcoming) {
        upcomingNextError.value = '';
        upcomingNextContinueOptions = { ...options };
        // 滑动触发弹窗时暂停视频；关闭弹窗时按原播放状态恢复
        upcomingNextWasPlaying = Boolean(videoEl.value && !videoEl.value.paused && !videoEl.value.ended);
        if (upcomingNextWasPlaying) {
          try { videoEl.value.pause(); } catch {}
        }
        upcomingNextSeason.value = upcoming;
        if (account.value) loadReservationsForRelated();
        return;
      }
      if (options.randomFallback) {
        playRandomSeries();
        return;
      }
      if (options.fallbackSeries) {
        const moved = await continueToNextSeriesFromLayer({
          skipPreviousProgressSave: options.skipPreviousProgressSave === true
        });
        if (!moved) showOSD('当前已是最后一部');
      }
    }

    async function loadReservationsForRelated() {
      if (!account.value) {
        reservedSeriesIds.value = new Set();
        return;
      }
      try {
        const ids = new Set();
        let page = 1;
        let hasMore = true;
        for (let guard = 0; hasMore && guard < 5; guard += 1) {
          const res = await fetch(`/api/reservations?page=${page}`, { headers: accountAuthHeaders() });
          const data = await res.json().catch(() => ({}));
          if (!res.ok || data?.success === false) break;
          for (const item of data.results || []) {
            if (item?.series_id) ids.add(String(item.series_id));
          }
          hasMore = !!data.hasMore;
          page += 1;
        }
        reservedSeriesIds.value = ids;
      } catch {}
    }

    async function toggleReservation(season) {
      if (!season?.series_id || reservationBusyId.value) return;
      if (!account.value) {
        notify('请先登录红果账号后再预约');
        openAccountModal();
        return;
      }
      const id = String(season.series_id);
      const currentlyReserved = reservedSeriesIds.value.has(id);
      reservationBusyId.value = id;
      try {
        const res = await fetch('/api/reservations', {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ seriesId: id, reserved: !currentlyReserved }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '预约操作失败');
        const next = new Set(reservedSeriesIds.value);
        if (data.reserved === false) next.delete(id);
        else next.add(id);
        reservedSeriesIds.value = next;
        notify(data.reserved === false ? '已取消预约' : `已预约《${season.series_title || '该剧'}》`);
      } catch (err) {
        notify(err.message || '预约操作失败，请稍后重试');
      } finally {
        reservationBusyId.value = '';
      }
    }

    function clearUpcomingNextSeasonCard() {
      const wasPlaying = upcomingNextWasPlaying;
      upcomingNextWasPlaying = false;
      upcomingNextSeason.value = null;
      upcomingNextError.value = '';
      upcomingNextContinueOptions = null;
      return wasPlaying;
    }

    function resumeVideoAfterUpcomingCard(wasPlaying) {
      if (!wasPlaying) return;
      const v = videoEl.value;
      if (v && v.paused && !v.ended) attemptAutoplay(v);
    }

    // 关闭下一季预约弹窗（点外部/返回/Esc/10 秒自动关闭）：按原逻辑继续
    async function dismissUpcomingNextSeason() {
      const cont = upcomingNextContinueOptions;
      const wasPlaying = clearUpcomingNextSeasonCard();
      // 只有“播完最后一集”触发的弹窗，关闭后继续下一部；手动滑动触发的弹窗关闭后恢复当前集播放
      if (cont?.fromEnded) {
        const moved = await continueToNextSeriesFromLayer({
          skipPreviousProgressSave: cont.skipPreviousProgressSave === true,
          randomFallback: cont.randomFallback === true,
        });
        if (!moved) resumeVideoAfterUpcomingCard(wasPlaying);
        return;
      }
      resumeVideoAfterUpcomingCard(wasPlaying);
    }

    // 弹窗作为当前部最后一集与下一部之间的中间层：滑动到弹窗后，继续下滑回最后一集
    function returnFromUpcomingNextSeasonToLastEpisode() {
      if (!upcomingNextSeason.value) return;
      const wasPlaying = clearUpcomingNextSeasonCard();
      resumeVideoAfterUpcomingCard(wasPlaying);
      showOSD('已返回当前剧最后一集');
    }

    // 弹窗层继续上滑/到时自动关闭：越过弹窗中间层，直接进入下一部第一集
    async function advancePastUpcomingNextSeason() {
      if (!upcomingNextSeason.value) return;
      const cont = upcomingNextContinueOptions;
      const wasPlaying = clearUpcomingNextSeasonCard();
      const moved = await continueToNextSeriesFromLayer({
        skipPreviousProgressSave: cont?.skipPreviousProgressSave === true,
        randomFallback: cont?.randomFallback === true || randomMode.value,
        forceFirstEpisode: true,
      });
      if (!moved) {
        resumeVideoAfterUpcomingCard(wasPlaying);
        showOSD('当前已是最后一部');
      }
    }

    function timeoutUpcomingNextSeason() {
      if (!upcomingNextSeason.value) return;
      advancePastUpcomingNextSeason();
    }

    let upcomingNextAutoCloseTimer = null;
    watch(upcomingNextSeason, card => {
      if (upcomingNextAutoCloseTimer) {
        clearTimeout(upcomingNextAutoCloseTimer);
        upcomingNextAutoCloseTimer = null;
      }
      if (!card) return;
      upcomingNextAutoCloseTimer = setTimeout(() => {
        upcomingNextAutoCloseTimer = null;
        if (reservationBusyId.value) return;
        if (upcomingNextSeason.value === card) timeoutUpcomingNextSeason();
      }, 10000);
    });

    async function toggleUpcomingNextReservation() {
      const card = upcomingNextSeason.value;
      if (!card || reservationBusyId.value) return;
      if (!account.value) {
        upcomingNextError.value = '请先登录红果账号';
        openAccountModal();
        return;
      }
      const id = String(card.series_id || '').trim();
      if (!id) return;
      const wasReserved = reservedSeriesIds.value.has(id);
      reservationBusyId.value = id;
      upcomingNextError.value = '';
      try {
        const res = await fetch('/api/reservations', {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ seriesId: id, reserved: !wasReserved, online: false }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '预约操作失败');
        const next = new Set(reservedSeriesIds.value);
        if (data.reserved === false || wasReserved) next.delete(id);
        else next.add(id);
        reservedSeriesIds.value = next;
        notify(wasReserved ? '已取消预约' : `已预约《${card.series_title || '该剧'}》`);
      } catch (err) {
        upcomingNextError.value = err.message || '预约操作失败，请稍后重试';
      } finally {
        reservationBusyId.value = '';
      }
    }

    function formatReservationPublishAt(publishAt) {
      const ms = Number(publishAt) || 0;
      if (!ms) return '';
      const date = new Date(ms);
      if (Number.isNaN(date.getTime())) return '';
      const year = date.getFullYear();
      const month = date.getMonth() + 1;
      const day = date.getDate();
      return year !== new Date().getFullYear() ? `${year}年${month}月${day}日` : `${month}月${day}日`;
    }

    function reservationPublishLabel(drama) {
      if (!drama || drama.source !== 'reservation' || drama.online) return '';
      const text = formatReservationPublishAt(drama.publish_at);
      return text ? `预计 ${text}上线` : '上线时间待定';
    }

    function reservationPublishTitle(drama) {
      if (!drama || drama.source !== 'reservation' || drama.online) return '';
      const ms = Number(drama.publish_at) || 0;
      if (!ms) return drama.note || '上线时间待定';
      const date = new Date(ms);
      if (Number.isNaN(date.getTime())) return drama.note || '上线时间待定';
      const time = `${date.getFullYear()}/${date.getMonth() + 1}/${date.getDate()} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
      return `预计上线时间：${time}${drama.note ? ' · ' + drama.note : ''}`;
    }

    function handlePosterCardClick(drama) {
      if (drama?.source === 'reservation' && !drama.online) return;
      if (drama?.upcoming) {
        notify('该短剧尚未上线，敬请期待');
        return;
      }
      // 榜单/筛选按当前结果列表顺序；历史/预约/搜索/收藏等其他入口回落到推荐列表第一条
      if (currentTab.value === 'rankings' || currentTab.value === 'filters') {
        setListTheaterQueue(catalogBuffer, drama?.series_id || '');
      } else {
        setRecommendTheaterQueue();
      }
      return openTheater(drama);
    }

    async function requestCancelReservation(seriesId, itemId = '', online = true) {
      const id = String(seriesId || '').trim();
      if (!id) throw new Error('预约剧集编号无效');
      const reservationItemId = String(itemId || '').trim();
      const payload = {
        seriesId: id,
        reserved: false,
        // 官方取消接口按预约条目 ID 提交，始终传 itemId，并区分已上线/未上线
        itemId: reservationItemId || id,
        online: online !== false,
      };
      const res = await fetch('/api/reservations', {
        method: 'POST',
        headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
        body: JSON.stringify(payload),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok || data?.success === false) throw new Error(data?.error || '取消预约失败');
      return data;
    }

    async function cancelReservationItem(drama) {
      const id = drama?.series_id ? String(drama.series_id) : '';
      if (!id || reservationBusyId.value) return;
      if (!account.value) {
        notify('请先登录红果账号');
        openAccountModal();
        return;
      }
      reservationBusyId.value = id;
      try {
        await requestCancelReservation(id, drama?.reservation_id || '', drama?.online !== false);
        const next = new Set(reservedSeriesIds.value);
        next.delete(id);
        reservedSeriesIds.value = next;
        catalogBuffer = catalogBuffer.filter(item => !(item?.source === 'reservation' && String(item?.series_id) === id));
        syncPosterVisible();
        saveReservationCache();
        notify('已取消预约');
      } catch (err) {
        notify(err.message || '取消预约失败，请稍后重试');
      } finally {
        reservationBusyId.value = '';
      }
    }

    async function deleteHistoryItem(drama) {
      const id = drama?.series_id ? String(drama.series_id) : '';
      if (!id || historyBusyId.value) return;
      historyBusyId.value = id;
      try {
        const endpoint = account.value ? '/api/account/history/delete' : '/api/history/delete';
        const res = await fetch(endpoint, {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ series_ids: [id] }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '删除历史失败');
        if (account.value && hasAccountHistoryCache()) {
          const items = accountHistoryCache.items.filter(item => String(item.series_id) !== id);
          accountHistoryCache = {
            ...accountHistoryCache,
            items,
            map: new Map(items.map(item => [String(item.series_id), item])),
          };
        }
        catalogBuffer = catalogBuffer.filter(item => String(item?.series_id) !== id);
        syncPosterVisible();
        notify('已删除历史记录');
        if (!currentDramas.value.length && hasMore.value) loadCatalog();
      } catch (err) {
        notify(err.message || '删除历史失败，请稍后重试');
      } finally {
        historyBusyId.value = '';
      }
    }

    async function cancelFavoriteItem(drama) {
      if (!account.value) {
        notify('请先登录红果账号');
        return;
      }
      const id = drama?.series_id ? String(drama.series_id) : '';
      if (!id || favoriteBusyId.value) return;
      favoriteBusyId.value = id;
      try {
        const res = await fetch('/api/account/favorites/toggle', {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ seriesId: id, favorite: false }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '取消收藏失败');
        updateAccountFavoritesCache(id, false);
        if (String(activeSeries.value?.series_id || '') === id) {
          if (isFavorited.value) favoriteCount.value = Math.max(0, favoriteCount.value - 1);
          isFavorited.value = false;
        }
        catalogBuffer = catalogBuffer.filter(item => String(item?.series_id) !== id);
        syncPosterVisible();
        notify('已取消收藏');
      } catch (err) {
        notify(err.message || '取消收藏失败，请稍后重试');
      } finally {
        favoriteBusyId.value = '';
      }
    }

    const AUTO_CANCEL_PENDING_KEY = 'hongguo_pending_reservation_cancel_v1';
    function loadPendingAutoCancels() {
      try {
        const all = JSON.parse(localStorage.getItem(AUTO_CANCEL_PENDING_KEY) || '{}');
        const key = currentAccountFavoritesKey();
        const map = key && all && typeof all[key] === 'object' && all[key] ? all[key] : {};
        return { ...map };
      } catch { return {}; }
    }
    function savePendingAutoCancels(map) {
      try {
        const key = currentAccountFavoritesKey();
        if (!key) return;
        let all = {};
        try { all = JSON.parse(localStorage.getItem(AUTO_CANCEL_PENDING_KEY) || '{}') || {}; } catch { all = {}; }
        if (map && Object.keys(map).length) all[key] = map; else delete all[key];
        localStorage.setItem(AUTO_CANCEL_PENDING_KEY, JSON.stringify(all));
      } catch {}
    }
    function setPendingAutoCancel(seriesId, itemId = '') {
      const map = loadPendingAutoCancels();
      map[String(seriesId)] = String(itemId || '');
      savePendingAutoCancels(map);
    }
    function clearPendingAutoCancel(seriesId) {
      const map = loadPendingAutoCancels();
      if (Object.prototype.hasOwnProperty.call(map, String(seriesId))) {
        delete map[String(seriesId)];
        savePendingAutoCancels(map);
      }
    }
    async function retryPendingAutoCancels() {
      if (!account.value || reservationBusyId.value) return;
      const map = loadPendingAutoCancels();
      const entries = Object.entries(map);
      if (!entries.length) return;
      for (const [seriesId, itemId] of entries) {
        try {
          await requestCancelReservation(seriesId, itemId);
          clearPendingAutoCancel(seriesId);
          const next = new Set(reservedSeriesIds.value);
          next.delete(seriesId);
          reservedSeriesIds.value = next;
          catalogBuffer = catalogBuffer.filter(item => !(item?.source === 'reservation' && String(item?.series_id) === seriesId));
          if (currentDramas.value.length !== catalogBuffer.slice(0, posterVisibleCount).length) syncPosterVisible();
          saveReservationCache();
        } catch (err) {
          console.error('重试自动取消预约失败:', err);
        }
      }
    }
    async function autoCancelOnlineReservation(seriesId, itemId = '') {
      const id = String(seriesId || '').trim();
      if (!id || !account.value || autoCancelledReservations.has(id)) return;
      autoCancelledReservations.add(id);
      try {
        await requestCancelReservation(id, itemId);
        clearPendingAutoCancel(id);
        const next = new Set(reservedSeriesIds.value);
        next.delete(id);
        reservedSeriesIds.value = next;
        catalogBuffer = catalogBuffer.filter(item => !(item?.source === 'reservation' && String(item?.series_id) === id));
        syncPosterVisible();
        saveReservationCache();
      } catch (err) {
        autoCancelledReservations.delete(id);
        setPendingAutoCancel(id, itemId);
        console.error('自动取消预约失败:', err);
      }
    }

    async function fetchOfficialRelatedSeasons(seriesId, currentItem, requestId) {
      try {
        const res = await fetch(`/api/series/${encodeURIComponent(seriesId)}/related`).then(r => r.json());
        if (requestId !== currentSeasonsRequest) return null;
        if (!res || res.success === false || !Array.isArray(res.results) || res.results.length === 0) return null;
        loadReservationsForRelated();
        const seen = new Set([String(currentItem.series_id)]);
        const currentSeason = Number(res.current_season_index) > 0 ? Number(res.current_season_index) : 0;
        const currentLabel = res.current_season_label || (currentSeason > 0 ? `第${currentSeason}季` : '');
        const result = [{
          ...currentItem,
          seasonNum: currentSeason,
          seasonLabel: currentLabel,
          isExplicit: currentSeason > 0 || Boolean(currentLabel),
          _sameSeries: true,
          _order: 0,
          upcoming: false
        }];
        let order = 1;
        for (const item of res.results) {
          const id = item?.series_id ? String(item.series_id) : '';
          if (!id || seen.has(id)) continue;
          seen.add(id);
          const sameSeries = item?.is_same_series === true;
          const officialSeason = sameSeries && Number(item?.season_index) > 0 ? Number(item.season_index) : 0;
          const seasonLabel = sameSeries
            ? (item?.season_label || (officialSeason > 0 ? `第${officialSeason}季` : ''))
            : (item?.season_label || '');
          result.push({
            series_id: id,
            series_title: item.series_title || '',
            cover: item.cover || '',
            total: Number(item.total || item.episode_count) || 0,
            social_info: item.social_info,
            tags: item.tags,
            seasonNum: officialSeason,
            seasonLabel,
            isExplicit: officialSeason > 0 || Boolean(seasonLabel),
            upcoming: !!item.upcoming,
            _sameSeries: sameSeries,
            _order: order++,
            source: item.source || 'related',
          });
        }
        result.sort((a, b) => {
          // 同一部剧的不同季（接口标记）排在最前面，按接口季号升序；同 IP 的剧保持接口顺序排后面
          if (Boolean(a._sameSeries) !== Boolean(b._sameSeries)) return a._sameSeries ? -1 : 1;
          if (a._sameSeries && a.seasonNum !== b.seasonNum) return a.seasonNum - b.seasonNum;
          if (a._sameSeries && Boolean(a.upcoming) !== Boolean(b.upcoming)) return a.upcoming ? 1 : -1;
          return (a._order || 0) - (b._order || 0);
        });
        return result;
      } catch {
        return null;
      }
    }

    async function fetchRelatedSeasons(series) {
      if (!series || !series.series_title) {
        relatedSeasons.value = [];
        seriesBaseTitle.value = '';
        return;
      }
      const requestId = ++currentSeasonsRequest;
      const { baseTitle, seasonNum, seasonLabel, isExplicit } = parseSeasonInfo(series.series_title);
      seriesBaseTitle.value = baseTitle;

      const currentItem = {
        series_id: series.series_id,
        series_title: series.series_title,
        cover: series.cover,
        total: series.episodes?.length || series.total || series.episode_count || 0,
        social_info: series.social_info,
        tags: series.tags,
        seasonNum,
        seasonLabel,
        isExplicit
      };

      const normBase = normalizeBaseTitle(baseTitle);
      const cacheKey = String(series.series_id || normBase || baseTitle);
      const cached = seasonsCache.get(cacheKey);
      if (cached && Array.isArray(cached) && cached.length > 0 && cached.some(s => s.series_id === currentItem.series_id)) {
        relatedSeasons.value = cached;
        return;
      }

      isCheckingSeasons.value = true;
      try {
        // 优先使用官方 App 相关作品接口：同系列多季 + 同 IP。接口成功即以接口数据为准，不再用剧名猜。
        const official = await fetchOfficialRelatedSeasons(currentItem.series_id, currentItem, requestId);
        if (requestId !== currentSeasonsRequest) return;
        if (official) {
          seasonsCache.set(cacheKey, official);
          relatedSeasons.value = official;
          return;
        }

        // 官方接口不可用或无数据时，回退到按剧名基名搜索
        const res1 = await fetch(`/api/search?keyword=${encodeURIComponent(baseTitle)}&page=1`).then(r => r.json());
        if (requestId !== currentSeasonsRequest) return;
        let list = Array.isArray(res1?.results) ? [...res1.results] : [];

        if (res1?.hasMore && list.length >= 5) {
          try {
            const res2 = await fetch(`/api/search?keyword=${encodeURIComponent(baseTitle)}&page=2`).then(r => r.json());
            if (requestId === currentSeasonsRequest && Array.isArray(res2?.results)) {
              list = list.concat(res2.results);
            }
          } catch (_) {}
        }
        if (requestId !== currentSeasonsRequest) return;

        const seenIds = new Set();
        const exactBaseIds = new Set([currentItem.series_id]);
        const result = [];

        seenIds.add(currentItem.series_id);
        result.push(currentItem);

        for (const item of list) {
          if (!item || !item.series_id || seenIds.has(item.series_id)) continue;
          const parsed = parseSeasonInfo(item.series_title);
          const itemNormBase = normalizeBaseTitle(parsed.baseTitle);

          if (itemNormBase === normBase || (normBase.length >= 4 && itemNormBase.includes(normBase))) {
            seenIds.add(item.series_id);
            if (itemNormBase === normBase) exactBaseIds.add(item.series_id);
            result.push({
              series_id: item.series_id,
              series_title: item.series_title,
              cover: item.cover,
              total: Number(item.total || item.episode_count) || 0,
              social_info: item.social_info,
              tags: item.tags,
              seasonNum: parsed.seasonNum,
              seasonLabel: parsed.seasonLabel,
              isExplicit: parsed.isExplicit
            });
          }
        }

        // 必须严格按季升序排好序: 1, 2, 3, ..., N
        result.sort((a, b) => {
          if (a.seasonNum !== b.seasonNum) return a.seasonNum - b.seasonNum;
          if (a.isExplicit && !b.isExplicit) return -1;
          if (!a.isExplicit && b.isExplicit) return 1;
          const aExact = exactBaseIds.has(a.series_id);
          const bExact = exactBaseIds.has(b.series_id);
          if (aExact && !bExact) return -1;
          if (!aExact && bExact) return 1;
          return (b.total || 0) - (a.total || 0);
        });

        seasonsCache.set(cacheKey, result);
        relatedSeasons.value = result;
      } catch (err) {
        if (requestId !== currentSeasonsRequest) return;
        console.warn('获取系列各季失败:', err);
        relatedSeasons.value = [currentItem];
      } finally {
        if (requestId === currentSeasonsRequest) {
          isCheckingSeasons.value = false;
        }
      }
    }

    function selectSeason(season) {
      if (!season || !season.series_id) return;
      if (season.series_id === activeSeries.value?.series_id) {
        closeSeasonsModal();
        return;
      }
      closeSeasonsModal();
      closeDramaDetail();
      sidebarTab.value = 'episodes';
      setRecommendTheaterQueue();
      return openTheater(season);
    }

    function openSeasonsModal() {
      showSeasonsModal.value = true;
      if (typeof nextTick === 'function') {
        nextTick(() => {
          const modal = document?.querySelector?.('.seasons-modal');
          modal?.focus?.();
        });
      }
    }

    function closeSeasonsModal() {
      showSeasonsModal.value = false;
      keepPlayerFocus();
    }

    function onSeasonsModalKeydown(e) {
      if (e.key === 'Escape') {
        e.stopPropagation();
        e.preventDefault();
        closeSeasonsModal();
      }
    }

    function searchSeriesGlobally(keyword) {
      closeSeasonsModal();
      closeDramaDetail();
      leaveTheater();
      searchKeyword.value = keyword || seriesBaseTitle.value;
      handleSearch();
    }

    function openSeasonsModalFromDetail() {
      closeDramaDetail();
      openSeasonsModal();
    }

    // ================= 沉浸式剧场与播放逻辑 =================

    function resetPlayback() {
      bytevc2Session?.stop();
      bytevc2Session = null;
      bytevc2Fallback = null;
      bytevc2FallbackActive = false;
      runtimeHevcFallbackTriggered = false;
      lastNearEndPrefetch = 0;
      prefetchedMediaVid = '';
      stopDanmakuAnimation();
      danmakuKey = '';
      progressReady = false;
      pendingResumeSec = 0;
      lastSeekTarget = null;
      resetStallWatchdog();
      currentTime.value = 0;
      duration.value = 0;
      bufferedPercent.value = 0;
      isPlaying.value = false;
    }

    function leaveTheater() {
      closeVolumePopup();
      hideDetailChrome();
      theaterRequest++;
      unlockControls();
      saveProgressNow();
      if (videoEl.value && typeof videoEl.value.pause === 'function') videoEl.value.pause();
      resetPlayback();
      loadingSeries.value = false;
      isBuffering.value = false;
      videoErrorMessage.value = '';
      lastRequestedDrama = null;
      videoResolution.value = { width: 0, height: 0 };
      setControlsHidden(false);
      clearTimeout(controlsHideTimer);
      showDramaDetailModal.value = false;
      showSeasonsModal.value = false;
      sidebarTab.value = 'episodes';
      viewMode.value = 'catalog';
      nextTick(() => updateBackToTopVisibility());
      autoFlowActive.value = false;
      flowDetailOpen.value = false;
      flowSwitching.value = false;
      introExpanded.value = false;
      activeOnlineReservationId = '';
      activeOnlineReservationItemId = '';
      revokeHomeEpisodeBlobs();
      homePrefetchSeq++;
      if (navigator.mediaSession) { navigator.mediaSession.playbackState = 'none'; navigator.mediaSession.metadata = null; }
    }

    async function openTheater(drama, options = {}) {
      if (!options?.keepMouseForward) mouseForwardStack.length = 0;
      upcomingNextSeason.value = null;
      upcomingNextError.value = '';
      upcomingNextContinueOptions = null;
      upcomingNextWasPlaying = false;
      nextSeasonResolveSeq++;
      hideDetailChrome();
      showBackToTop.value = false;
      autoFlowActive.value = !!options.autoFlow;
      introExpanded.value = false;
      const request = ++theaterRequest;
      const feedImpression = drama && typeof drama === 'object' && drama._feed_impression && drama._feed_impression.group_id
        ? drama._feed_impression : null;
      if (feedImpression) {
        const impressionCategory = AUTO_FLOW_TABS.includes(String(flowTab || '')) ? String(flowTab) : String(currentTab.value || 'recommend');
        setTimeout(() => {
          if (request !== theaterRequest) return;
          fetch('/api/catalog/impression', {
            method: 'POST',
            headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
            body: JSON.stringify({ category: impressionCategory, impression: feedImpression }),
          }).catch(() => {});
        }, 300);
      }
      unlockControls();
      if (isFullscreen.value) {
        // 全屏下跨部切换下一部时同样保持控件隐藏
        lockControlsForAutoAdvance();
        setControlsHidden(true);
      }
      lastMouseX = -1;
      lastMouseY = -1;
      lastRequestedDrama = drama;
      if (viewMode.value !== 'theater') {
        catalogScrollTop = window.scrollY || 0;
      }
      if (!options.skipPreviousProgressSave) saveProgressNow();
      if (videoEl.value && typeof videoEl.value.pause === 'function') videoEl.value.pause();
      resetPlayback();
      resetComments();
      prefetchedMediaVids.clear();
      videoResolution.value = { width: 0, height: 0 };
      streamRefreshTick.value = 0;
      videoErrorMessage.value = '';
      loadingSeries.value = true;
      isBuffering.value = true;
      activeEpisodes.value = [];
      activeEpisodeIndex.value = Number(drama?.watched_index) || 1;
      isFavorited.value = false;
      isLiked.value = false;
      likeTouched = false;
      favoriteTouched = false;
      likeCount.value = Number(drama?.social_info?.like_count) || 0;
      favoriteCount.value = Number(drama?.social_info?.favorite_count) || 0;
      relatedSeasons.value = [];
      seriesBaseTitle.value = '';
      sidebarTab.value = 'episodes';
      sidebarIntroExpanded.value = false;
      currentGroup.value = { start: 1, end: 30 };
      const previousSeriesId = String(activeSeries.value?.series_id || '');
      const nextSeriesId = String(drama?.series_id || '');
      if (!options.fromTheaterBack && previousSeriesId && nextSeriesId && previousSeriesId !== nextSeriesId) {
        theaterBackHistory.push({ ...activeSeries.value });
        if (theaterBackHistory.length > 30) theaterBackHistory.shift();
      }
      activeSeries.value = {
        series_id: String(drama?.series_id || ''),
        series_title: drama?.series_title || '加载中...',
        cover: drama?.cover || '',
        total: Number(drama?.episode_count || drama?.total) || 0,
        intro: drama?.description || drama?.intro || '',
        tags: Array.isArray(drama?.tags) ? drama.tags : [],
        social_info: drama?.social_info || null,
        official_badge: drama?.official_badge || '',
        official_badge_color: drama?.official_badge_color || '',
        celebrities: []
      };
      activeOnlineReservationId = drama?.source === 'reservation' && drama?.online
        ? String(drama.series_id || '')
        : '';
      activeOnlineReservationItemId = activeOnlineReservationId && drama?.reservation_id
        ? String(drama.reservation_id)
        : '';
      viewMode.value = 'theater';
      reportClientLog('INFO', `打开短剧剧场: 《${drama.series_title || ''}》(seriesId=${drama.series_id})`);
      if (account.value && drama?.series_id) {
        const favoriteSeriesId = String(drama.series_id);
        loadAccountFavorites()
          .then(items => {
            if (request !== theaterRequest || String(activeSeries.value?.series_id || '') !== favoriteSeriesId) return;
            isFavorited.value = items.some(item => String(item.series_id) === favoriteSeriesId);
          })
          .catch(() => {});
        loadAccountLikes()
          .then(items => {
            if (request !== theaterRequest || String(activeSeries.value?.series_id || '') !== favoriteSeriesId || likeTouched) return;
            isLiked.value = items.some(item => String(item.series_id) === favoriteSeriesId);
          })
          .catch(() => {});
      }
      let accountHistoryEntry = null;
      if (account.value && drama?.series_id) {
        if (!hasAccountHistoryCache()) {
          await Promise.race([
            loadAccountHistory().catch(() => null),
            new Promise(resolve => setTimeout(resolve, 1500)),
          ]);
          if (request !== theaterRequest) return;
        }
        accountHistoryEntry = getAccountHistoryEntry(drama.series_id);
      }


      // 推荐流卡片自带分集或已预取详情时直接起播，不等待慢速的 /api/series 详情接口；详情在后台补齐
      const prefetchedDetail = seriesDetailPrefetch.get(String(drama?.series_id || '')) || null;
      const presetEpisodes = normalizedEpisodes(
        Array.isArray(drama?.episodes) && drama.episodes.length ? drama.episodes : prefetchedDetail?.episodes
      );
      let fastStarted = false;
      if (presetEpisodes.length) {
        const firstEpisodeIndex = presetEpisodes[0].vid_index;
        const lastEpisodeIndex = presetEpisodes[presetEpisodes.length - 1].vid_index;
        const fallbackIndex = options.fallbackTarget === 'last' ? lastEpisodeIndex : firstEpisodeIndex;
        let targetIndex = fallbackIndex;
        let resumeSec = 0;
        const savedProgress = drama.saved_progress;
        if (options.forceLastEpisode) {
          targetIndex = lastEpisodeIndex;
          resumeSec = 0;
        } else if (options.forceFirstEpisode) {
          targetIndex = firstEpisodeIndex;
          resumeSec = 0;
        } else if (savedProgress && Number(savedProgress.episode_index) > 0 &&
            Number(savedProgress.updated_at) > Number(accountHistoryEntry?.updated_at || 0)) {
          targetIndex = Number(savedProgress.episode_index);
          resumeSec = Number(savedProgress.position_sec) || 0;
        } else if (accountHistoryEntry && Number(accountHistoryEntry.episode_index) > 0) {
          targetIndex = Number(accountHistoryEntry.episode_index);
          resumeSec = Number(accountHistoryEntry.position_sec) || 0;
        } else if (savedProgress) {
          targetIndex = Number(savedProgress.episode_index) || fallbackIndex;
          resumeSec = Number(savedProgress.position_sec) || 0;
        } else if (Number(drama.watched_index) > 0) {
          targetIndex = Number(drama.watched_index);
        }
        if (!presetEpisodes.some(ep => ep.vid_index === targetIndex)) {
          targetIndex = fallbackIndex;
          resumeSec = 0;
        }
        if (targetIndex === lastEpisodeIndex) {
          // 最后一集已播完（按集进度已清除）时从 0 重播最后一集，避免打开即进入下一部
          const episodeResume = episodeResumeSecFor(drama?.series_id, targetIndex);
          resumeSec = episodeResume > 0 ? episodeResume : 0;
        } else if (!(resumeSec > 0)) {
          resumeSec = episodeResumeSecFor(drama?.series_id, targetIndex);
        }
        activeEpisodes.value = presetEpisodes;
        loadingSeries.value = false;
        activeEpisodeIndex.value = targetIndex;
        if (shouldMarkWatchedNow()) markWatched(targetIndex);
        const groups = episodeGroups.value;
        currentGroup.value = groups.find(g => targetIndex >= g.start && targetIndex <= g.end) || groups[0] || { start: 1, end: 30 };
        pendingResumeSec = resumeSec;
        recordOpenedHistoryNow({ positionSec: resumeSec, durationSec: 0 });
        showEpisodeOsd();
        resetStallWatchdog();
        loadDanmaku();
        loadComments(true);
        if (options.autoFlow && !flowDetailOpen.value) scheduleHomeFlowPrefetch();
        fastStarted = true;
        await nextTick();
        if (request !== theaterRequest) return;
        keepPlayerFocus();
        if (options.autoPlay === false) {
          isBuffering.value = false;
          try { videoEl.value?.pause?.(); } catch {}
        } else if (videoEl.value) {
          attemptAutoplay(videoEl.value);
        }
      }

      try {
        const detailKey = String(drama.series_id || '');
        let detail = seriesDetailPrefetch.get(detailKey) || null;
        if (detail) {
          seriesDetailPrefetch.delete(detailKey);
        } else {
          detail = await fetch(`/api/series/${encodeURIComponent(drama.series_id)}`, { headers: accountAuthHeaders() }).then(r => r.json());
        }
        if (request !== theaterRequest) return;
        if (!detail || !Array.isArray(detail.episodes) || detail.episodes.length === 0) {
          if (fastStarted) {
            reportClientLog('WARN', `后台补齐短剧详情失败，继续使用推荐分集: seriesId=${drama.series_id}`);
            return;
          }
          throw new Error(detail?.error || '获取该短剧分集失败，请重试');
        }

        if (!detail.intro && drama?.description) {
          detail.intro = drama.description;
        }
        if ((!detail.tags || detail.tags.length === 0) && Array.isArray(drama?.tags)) {
          detail.tags = drama.tags;
        }
        if (!detail.official_badge && drama?.official_badge) {
          detail.official_badge = drama.official_badge;
          detail.official_badge_color = drama.official_badge_color || '';
        }
        activeSeries.value = detail;
        if (!likeTouched) likeCount.value = Number(detail?.social_info?.like_count) || 0;
        if (!favoriteTouched) favoriteCount.value = Number(detail?.social_info?.favorite_count) || 0;
        fetchRelatedSeasons(detail);
        const savedWatched = Array.isArray(detail.saved_progress?.watched_indexes) ? detail.saved_progress.watched_indexes : [];
        const watchedSet = new Set(watchedMap.value.get(detail.series_id) || []);
        for (const index of savedWatched) {
          if (Number.isInteger(index) && index > 0) watchedSet.add(index);
        }
        const nextWatchedMap = new Map(watchedMap.value);
        nextWatchedMap.set(detail.series_id, watchedSet);
        watchedMap.value = nextWatchedMap;
        if (account.value && accountFavoritesCache.key === currentAccountFavoritesKey() && Array.isArray(accountFavoritesCache.items)) {
          isFavorited.value = accountFavoritesCache.items.some(item => String(item.series_id) === String(detail.series_id));
        } else {
          isFavorited.value = !!detail.is_favorite;
        }

        if (fastStarted) {
          // 只补齐详情元数据；不打断当前已经开始的播放/已切换的集数
          const currentIndex = activeEpisodeIndex.value;
          if (shouldMarkWatchedNow()) markWatched(currentIndex);
          const detailedEpisodes = normalizedEpisodes(detail.episodes);
          if (detailedEpisodes.some(ep => ep.vid_index === currentIndex)) activeEpisodes.value = detailedEpisodes;
          loadComments();
          return;
        }

        loadingSeries.value = false;
        activeEpisodes.value = normalizedEpisodes(detail.episodes);
        if (options.autoFlow && !flowDetailOpen.value) scheduleHomeFlowPrefetch();

        // 计算初始选集分组
        const groups = episodeGroups.value;
        currentGroup.value = groups[0] || { start: 1, end: 30 };

        // 默认恢复上次观看进度或第一集
        const firstEpisodeIndex = activeEpisodes.value[0].vid_index;
        const lastEpisodeIndex = activeEpisodes.value[activeEpisodes.value.length - 1].vid_index;
        const fallbackIndex = options.fallbackTarget === 'last' ? lastEpisodeIndex : firstEpisodeIndex;
        let targetIndex = fallbackIndex;
        let resumeSec = 0;
        const savedProgress = detail.saved_progress;
        if (options.forceLastEpisode) {
          targetIndex = lastEpisodeIndex;
          resumeSec = 0;
        } else if (options.forceFirstEpisode) {
          targetIndex = firstEpisodeIndex;
          resumeSec = 0;
        } else if (savedProgress && Number(savedProgress.episode_index) > 0 &&
            Number(savedProgress.updated_at) > Number(accountHistoryEntry?.updated_at || 0)) {
          targetIndex = Number(savedProgress.episode_index);
          resumeSec = Number(savedProgress.position_sec) || 0;
        } else if (accountHistoryEntry && Number(accountHistoryEntry.episode_index) > 0) {
          targetIndex = Number(accountHistoryEntry.episode_index);
          resumeSec = Number(accountHistoryEntry.position_sec) || 0;
        } else if (savedProgress) {
          targetIndex = Number(savedProgress.episode_index) || fallbackIndex;
          resumeSec = Number(savedProgress.position_sec) || 0;
        }

        if (!activeEpisodes.value.some(ep => ep.vid_index === targetIndex)) {
          targetIndex = fallbackIndex;
          resumeSec = 0;
        }
        if (targetIndex === lastEpisodeIndex) {
          // 最后一集已播完（按集进度已清除）时从 0 重播最后一集，避免打开即进入下一部
          const episodeResume = episodeResumeSecFor(detail.series_id || activeSeries.value?.series_id, targetIndex);
          resumeSec = episodeResume > 0 ? episodeResume : 0;
        } else if (!(resumeSec > 0)) {
          resumeSec = episodeResumeSecFor(detail.series_id || activeSeries.value?.series_id, targetIndex);
        }
        activeEpisodeIndex.value = targetIndex;
        if (shouldMarkWatchedNow()) markWatched(targetIndex);
        showEpisodeOsd();
        resetStallWatchdog();
        loadDanmaku();
        loadComments(true);
        // 定位所属分组
        const matchedGroup = groups.find(g => targetIndex >= g.start && targetIndex <= g.end);
        if (matchedGroup) currentGroup.value = matchedGroup;

        pendingResumeSec = resumeSec;
        recordOpenedHistoryNow({ positionSec: resumeSec, durationSec: 0 });

        await nextTick();
        keepPlayerFocus();
        if (options.autoPlay === false) {
          isBuffering.value = false;
          try { videoEl.value?.pause?.(); } catch {}
        } else if (videoEl.value) {
          attemptAutoplay(videoEl.value);
        }
      } catch (err) {
        if (request !== theaterRequest) return;
        if (fastStarted) {
          reportClientLog('WARN', `后台补齐短剧详情失败，继续使用推荐分集: seriesId=${drama.series_id}, ${err.message}`);
          return;
        }
        console.error('打开剧场失败:', err);
        loadingSeries.value = false;
        isBuffering.value = false;
        flowSwitching.value = false;
        videoErrorMessage.value = '加载剧集失败：' + (err.message || '请稍后重试') + '；若反复失败，请稍后重试或切换其他短剧';
        notify('加载剧集失败: ' + err.message);
      }
    }

    function closeTheater() {
      releaseRightHold();
      const wasAutoFlow = autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value);
      if (wasAutoFlow) {
        if (flowDetailOpen.value) {
          // 从详情播放页返回首页全屏自动播放画面：先保存当前播放进度，再回到首页画布
          saveProgressNow();
          flowDetailOpen.value = false;
          scheduleHomeFlowPrefetch();
          if (videoEl.value?.paused) attemptAutoplay(videoEl.value);
        }
        // 自动播放流首页就是主页，本身不能再返回/退出
        return;
      }
      leaveTheater();
      if (['history', 'favorites'].includes(currentTab.value)) loadCatalog();
      nextTick(() => window.scrollTo?.(0, catalogScrollTop));
    }

    function switchEpisode(ep, options = {}) {
      if (activeEpisodeIndex.value === ep.vid_index) return;
      if (isFullscreen.value) {
        // 全屏切集时保持控件（含进度条）隐藏，旧 video 的 pause 与新 video 的 play 事件都不能将其唤醒
        lockControlsForAutoAdvance();
        setControlsHidden(true);
      }
      releaseRightHold();
      if (!options.skipPreviousProgressSave) saveProgressNow();
      const seriesId = String(activeSeries.value?.series_id || '');
      const resumeSec = episodeResumeSecFor(seriesId, ep.vid_index);
      resetPlayback();
      resetComments();
      videoErrorMessage.value = '';
      streamRefreshTick.value = 0;
      isBuffering.value = true;
      activeEpisodeIndex.value = ep.vid_index;
      if (shouldMarkWatchedNow()) markWatched(ep.vid_index);
      // 与手机端播放页切换剧集一致：新一集立即记录并上报历史；该集看过则从上次进度续播
      pendingResumeSec = resumeSec;
      recordOpenedHistoryNow({ positionSec: resumeSec, durationSec: 0 });
      showEpisodeOsd();
      loadDanmaku();
      loadComments(true);
      currentTime.value = resumeSec;

      nextTick(() => {
        if (videoEl.value) {
          try { videoEl.value.currentTime = resumeSec > 0 ? resumeSec : 0; } catch (_) {}
          attemptAutoplay(videoEl.value);
        }
        keepPlayerFocus();
      });
    }

    function playPrevEpisode() {
      if (activeEpisodeIndex.value <= 1) return;
      const prev = activeEpisodes.value.find(e => e.vid_index === activeEpisodeIndex.value - 1);
      if (prev) {
        // 同步分组
        const group = episodeGroups.value.find(g => prev.vid_index >= g.start && prev.vid_index <= g.end);
        if (group) currentGroup.value = group;
        switchEpisode(prev);
      }
    }

    function playNextEpisode(options = {}) {
      if (activeEpisodeIndex.value >= activeEpisodes.value.length) return;
      const next = activeEpisodes.value.find(e => e.vid_index === activeEpisodeIndex.value + 1);
      if (next) {
        // 同步分组
        const group = episodeGroups.value.find(g => next.vid_index >= g.start && next.vid_index <= g.end);
        if (group) currentGroup.value = group;
        switchEpisode(next, options);
      }
    }

    // 详情页上下集导航：当前部内切换；到边界时跨到上一部最后一集 / 下一部第一集（有播放记录则恢复记录集数）
    function playDetailEpisode(direction) {
      const episodes = activeEpisodes.value.slice().sort((a, b) => Number(a.vid_index) - Number(b.vid_index));
      const currentPos = episodes.findIndex(ep => ep.vid_index === activeEpisodeIndex.value);
      const target = currentPos >= 0 ? episodes[currentPos + direction] : null;
      if (target) {
        const group = episodeGroups.value.find(g => target.vid_index >= g.start && target.vid_index <= g.end);
        if (group) currentGroup.value = group;
        switchEpisode(target);
        return;
      }
      if (direction > 0) {
        // 与播完最后一集一致：优先下一季，其次未上线预约卡片，最后按原模式切下一部
        continueAfterLastEpisode();
        return;
      }
      if (openPreviousSeriesLastEpisode()) return;
      if (autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value)) {
        openAdjacentSeriesInDetail(direction);
      } else {
        showOSD('已经是第一集');
      }
    }

    function setRecommendTheaterQueue() {
      theaterQueue = { mode: 'recommend', list: [], anchor: '', nextMap: new Map() };
    }
    function setListTheaterQueue(list, anchor) {
      theaterQueue = {
        mode: 'list',
        list: Array.isArray(list) ? list.slice() : [],
        anchor: String(anchor || ''),
        nextMap: new Map(),
      };
    }

    async function loadRecommendQueuePage() {
      const state = recommendQueueState;
      if (!state.hasMore) return false;
      if (state.loading) return state.loading;
      const page = state.nextPage;
      const task = (async () => {
        try {
          const res = await fetch(`/api/catalog?category=recommend&page=${page}`, { headers: accountAuthHeaders() });
          const data = await res.json().catch(() => ({}));
          if (!res.ok || data?.error || data?.success === false) return false;
          state.nextPage = page + 1;
          state.hasMore = !!data?.hasMore;
          const results = Array.isArray(data?.results) ? data.results : [];
          if (!results.length) state.hasMore = false;
          for (const item of results) {
            const id = String(item?.series_id || '');
            if (!id || state.seen.has(id)) continue;
            state.seen.add(id);
            state.items.push(item);
          }
          return true;
        } catch {
          return false;
        } finally {
          state.loading = null;
        }
      })();
      state.loading = task;
      return task;
    }

    async function nextRecommendQueueSeries(anchor) {
      const state = recommendQueueState;
      if (!state.items.length || state.nextPage === 1) await loadRecommendQueuePage();
      if (!state.items.length) return null;
      if (!anchor) return state.items[0];
      let idx = state.items.findIndex(item => String(item?.series_id || '') === String(anchor));
      if (idx < 0) return state.items[0];
      let guard = 0;
      while (idx + 1 >= state.items.length && state.hasMore && guard++ < 3) {
        const before = state.items.length;
        const ok = await loadRecommendQueuePage();
        if (!ok || state.items.length === before) break;
        idx = state.items.findIndex(item => String(item?.series_id || '') === String(anchor));
        if (idx < 0) return state.items[0];
      }
      return state.items[idx + 1] || null;
    }

    async function nextTheaterQueueSeries() {
      if (!theaterQueue) return null;
      const currentId = String(activeSeries.value?.series_id || '');
      if (currentId && theaterQueue.nextMap?.has(currentId)) {
        const cached = theaterQueue.nextMap.get(currentId);
        if (cached && String(cached.series_id || '') !== currentId) return cached;
      }
      let next = null;
      if (theaterQueue.mode === 'recommend') {
        next = await nextRecommendQueueSeries(theaterQueue.anchor || '');
      } else if (theaterQueue.mode === 'list') {
        const list = Array.isArray(theaterQueue.list) ? theaterQueue.list : [];
        if (list.length) {
          let idx = list.findIndex(item => String(item?.series_id || '') === String(theaterQueue.anchor));
          if (idx < 0 && activeSeries.value) {
            idx = list.findIndex(item => String(item?.series_id || '') === String(activeSeries.value?.series_id || ''));
          }
          if (idx >= 0) next = list[idx + 1] || null;
        }
      }
      if (next && currentId && String(next.series_id || '') !== currentId) {
        if (!theaterQueue.nextMap) theaterQueue.nextMap = new Map();
        theaterQueue.nextMap.set(currentId, next);
      }
      return next;
    }

    async function playNextSeriesFromTheaterQueue(options = {}) {
      const next = await nextTheaterQueueSeries();
      if (!next?.series_id) return false;
      if (String(next.series_id) === String(activeSeries.value?.series_id || '')) return false;
      if (theaterQueue) theaterQueue.anchor = String(next.series_id);
      await openTheater(next, {
        autoPlay: true,
        forceFirstEpisode: true,
        skipPreviousProgressSave: options.skipPreviousProgressSave === true,
      });
      return true;
    }

    // 弹窗中间层之后/自动播完最后一集：按本次来源队列进入下一部
    async function continueToNextSeriesFromLayer(options = {}) {
      if (options.randomFallback) {
        await playRandomSeries();
        return true;
      }
      if (autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value)) {
        await playNextSeriesFlow({
          skipPreviousProgressSave: options.skipPreviousProgressSave === true,
          forceFirstEpisode: options.forceFirstEpisode === true,
        });
        return true;
      }
      return playNextSeriesFromTheaterQueue({
        skipPreviousProgressSave: options.skipPreviousProgressSave === true,
        forceFirstEpisode: options.forceFirstEpisode === true,
      });
    }

    function continueAfterLastEpisode(options = {}) {
      if (autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value)) {
        playNextSeasonOrSeriesFlow({ fallbackSeries: true, ...options });
        return;
      }
      if (randomMode.value) {
        playNextSeasonOrSeriesFlow({ randomFallback: true, ...options });
        return;
      }
      playNextSeasonOrSeriesFlow({ fallbackSeries: true, ...options });
    }
    function playPrevDetailEpisode() { playDetailEpisode(-1); }
    function playNextDetailEpisode() { playDetailEpisode(1); }

    // 跨部/跨季浏览历史：统一按当前播放历史返回上一部并停留在最后一集
    const theaterBackHistory = [];
    function openPreviousSeriesLastEpisode() {
      if (!theaterBackHistory.length) return false;
      const prev = theaterBackHistory[theaterBackHistory.length - 1];
      const keepAutoFlow = autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value);
      if (keepAutoFlow && flowHistoryIndex > 0 &&
          String(flowHistory[flowHistoryIndex - 1]?.series_id || '') === String(prev?.series_id || '')) {
        flowHistoryIndex -= 1;
      }
      theaterBackHistory.pop();
      if (!prev?.series_id) return true;
      if (theaterQueue) theaterQueue.anchor = String(prev.series_id || '');
      openTheater(prev, { autoFlow: keepAutoFlow, autoPlay: true, forceLastEpisode: true, fromTheaterBack: true });
      return true;
    }

    let detailWheelLockUntil = 0;
    function canDetailNavigateFromEvent(e) {
      if (viewMode.value !== 'theater' || flowImmersive.value) return false;
      if (isTextEditingTarget(e?.target)) return false;
      if (showDramaDetailModal.value || showSeasonsModal.value || showAccountModal.value || showDeviceModal.value ||
          showShortcutsModal.value || showAboutModal.value || showAppMenu.value || showSearchInput.value || activeActor.value) return false;
      if (e?.target?.closest?.('.theater-sidebar, .player-controls, .app-header, .volume-popup, .danmaku-panel, .account-modal-overlay, .actor-modal-overlay, .modal-overlay')) return false;
      return true;
    }

    function handleDetailWheel(e) {
      if (!canDetailNavigateFromEvent(e)) return false;
      const deltaY = Number(e.deltaY) || 0;
      if (Math.abs(deltaY) < 4) return false;
      e.preventDefault?.();
      const now = Date.now();
      if (now < detailWheelLockUntil) return true;
      detailWheelLockUntil = now + 300;
      if (deltaY > 0) playNextDetailEpisode();
      else playPrevDetailEpisode();
      return true;
    }

    function togglePlay() {
      if (!videoEl.value) return;
      if (videoEl.value.paused) {
        videoEl.value.play().catch(console.error);
      } else {
        videoEl.value.pause();
      }
      keepPlayerFocus();
    }

    // 以“最近一次主动 seek 的目标”为基准计算位移，避免 media 元素尚未完成上一次 seek 时反复定位到同一点。
    function seekToTime(target) {
      const video = videoEl.value;
      if (!video) return;
      if (Number.isFinite(duration.value) && duration.value > 0) {
        target = Math.max(0, Math.min(duration.value, target));
      } else {
        target = Math.max(0, target);
      }
      lastSeekTarget = target;
      lastSeekAt = Date.now();
      video.currentTime = target;
      currentTime.value = target;
      lastProgressAt = Date.now();
      lastProgressSec = target;
    }

    function seekByDelta(delta) {
      const video = videoEl.value;
      if (!video) return;
      // 连续按键间隔很短时沿用上一次目标，保证多次快退可以持续累加。
      const base = lastSeekTarget !== null && Date.now() - lastSeekAt < 1500
        ? lastSeekTarget
        : (Number(video.currentTime) || 0);
      seekToTime(base + delta);
    }

    function seekByClick(e) {
      if (!videoEl.value || !duration.value) return;
      const rect = e.currentTarget.getBoundingClientRect();
      const clickX = e.clientX - rect.left;
      const targetPercent = Math.max(0, Math.min(1, clickX / rect.width));
      seekToTime(targetPercent * duration.value);
      keepPlayerFocus();
    }

    function changeSpeed(event) {
      if (videoEl.value) {
        videoEl.value.playbackRate = parseFloat(playbackRate.value);
      }
      event?.target?.blur?.();
      keepPlayerFocus();
    }

    function changeVolume(event) {
      if (videoEl.value) {
        videoEl.value.volume = parseFloat(volume.value);
        isMuted.value = (videoEl.value.volume === 0);
        videoEl.value.muted = isMuted.value;
      }
      if (!isMuted.value) volumeBeforeMute = null;
      event?.target?.blur?.();
      keepPlayerFocus();
    }

    function toggleMute() {
      const current = Math.max(0, Math.min(1, Number(volume.value) || 0));
      if (!isMuted.value) {
        volumeBeforeMute = current;
        isMuted.value = true;
        if (videoEl.value) videoEl.value.muted = true;
        savePreferences({ isMuted: true });
      } else {
        let restored = volumeBeforeMute != null ? Number(volumeBeforeMute) : current;
        if (!(restored > 0)) restored = current > 0 ? current : 0.1;
        if (!(restored > 0)) restored = 0.1;
        restored = Math.round(Math.max(0.01, Math.min(1, restored)) * 100) / 100;
        volume.value = restored;
        isMuted.value = false;
        volumeBeforeMute = null;
        if (videoEl.value) {
          videoEl.value.volume = restored;
          videoEl.value.muted = false;
        }
        savePreferences({ volume: restored, isMuted: false });
      }
      keepPlayerFocus();
    }

    // 画面自适应模式: 'contain' (完整居中) | 'cover' (铺满视口)
    const fitMode = ref('contain');
    function toggleFitMode() {
      fitMode.value = fitMode.value === 'contain' ? 'cover' : 'contain';
      savePreferences({ fitMode: fitMode.value });
      keepPlayerFocus();
    }

    // 单击播放/暂停，双击切换全屏 (250ms 消抖防冲突)
    let videoClickTimer = null;
    function handleVideoClick() {
      if (videoClickTimer) {
        clearTimeout(videoClickTimer);
        videoClickTimer = null;
        toggleFullscreen();
      } else {
        videoClickTimer = setTimeout(() => {
          videoClickTimer = null;
          togglePlay();
        }, 250);
      }
    }

    function toggleFullscreen() {
      if (!videoEl.value) return;
      if (!document.fullscreenElement) {
        const target = videoEl.value.closest?.('.player-container') || videoEl.value;
        target.requestFullscreen().catch(err => {
          notify('全屏模式调用失败: ' + err.message);
        });
      } else {
        document.exitFullscreen().catch(console.error);
      }
      keepPlayerFocus();
    }

    async function toggleFavCurrent() {
      if (!activeSeries.value) return;
      if (!account.value) {
        notify('请先登录红果账号');
        return;
      }
      const seriesId = String(activeSeries.value.series_id || '');
      favoriteTouched = true;
      try {
        const previous = isFavorited.value;
        const target = !previous;
        const res = await fetch('/api/account/favorites/toggle', {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ seriesId, favorite: target }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || '收藏保存失败');
        const actual = data.is_favorite !== false ? target : false;
        if (actual !== previous) favoriteCount.value = Math.max(0, favoriteCount.value + (actual ? 1 : -1));
        isFavorited.value = actual;
        updateAccountFavoritesCache(seriesId, isFavorited.value);
      } catch (err) {
        console.error('收藏切换失败:', err);
        notify(err.message || '收藏保存失败，请稍后重试');
      } finally {
        keepPlayerFocus();
      }
    }

    async function toggleLikeCurrent() {
      if (!account.value) {
        notify('请先登录红果账号');
        return;
      }
      if (likeBusy.value) return;
      const seriesId = String(activeSeries.value?.series_id || '');
      if (!seriesId) return;
      likeTouched = true;
      const previous = isLiked.value;
      const target = !previous;
      const beforeCount = likeCount.value;
      isLiked.value = target;
      likeCount.value = Math.max(0, beforeCount + (target ? 1 : -1));
      likeBusy.value = true;
      try {
        const res = await fetch('/api/account/likes/toggle', {
          method: 'POST',
          headers: accountAuthHeaders({ 'Content-Type': 'application/json' }),
          body: JSON.stringify({ seriesId, liked: target }),
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok || data?.success === false) throw new Error(data?.error || (target ? '点赞失败' : '取消点赞失败'));
        const actual = data.is_liked !== false ? target : false;
        if (actual !== target) {
          isLiked.value = actual;
          likeCount.value = Math.max(0, beforeCount + (actual ? 1 : -1));
        }
        updateAccountLikesCache(seriesId, actual);
      } catch (err) {
        isLiked.value = previous;
        likeCount.value = beforeCount;
        notify(err.message || '点赞失败，请稍后重试');
      } finally {
        likeBusy.value = false;
        keepPlayerFocus();
      }
    }

    function formatCount(value) {
      const n = Math.max(0, Math.floor(Number(value) || 0));
      if (n < 1000) return String(n);
      if (n < 10000) {
        const tenths = Math.floor(n / 100);
        const whole = Math.floor(tenths / 10);
        const frac = tenths % 10;
        return frac === 0 ? `${whole}k` : `${whole}.${frac}k`;
      }
      const hundredths = Math.floor(n / 100);
      const whole = Math.floor(hundredths / 100);
      const frac = hundredths % 100;
      const fracText = frac === 0 ? '' : (frac % 10 === 0 ? `.${Math.floor(frac / 10)}` : `.${String(frac).padStart(2, '0')}`);
      return `${whole}${fracText}万`;
    }

    // ================= 播放器事件回调 =================

    function onPlay(event) {
      if (event && event.target !== videoEl.value) return;
      flowSwitching.value = false;
      if (autoFlowActive.value && !flowDetailOpen.value) startHomeBlobPrefetch();
      isPlaying.value = true;
      loadDanmaku();
      loadComments();
      startDanmakuAnimation();
      danmakuEngine?.play?.();
      if (navigator.mediaSession) navigator.mediaSession.playbackState = 'playing';
      isBuffering.value = false;
      notePlaybackProgress();
      // play 事件只代表播放指令生效，不能等同于首帧/元数据已就绪，避免排障时误判。
      reportClientLog('INFO', `播放器起播: 《${activeSeries.value?.series_title || ''}》 第 ${activeEpisodeIndex.value} 集, playEventOnly=true, duration=${duration.value}, readyState=${videoEl.value?.readyState ?? 'n/a'}`);
      // resetControlsTimer 会按静默期决定是否唤醒控件：自动连播切集静默期内保持隐藏，用户主动起播则正常唤醒。
      resetControlsTimer();
    }

    function checkVideoDimensionsFallback(video) {
      if (!video || !hevcSupported.value || runtimeHevcFallbackTriggered) return false;
      if (bytevc2Session || bytevc2FallbackActive) return false;
      if (typeof video.videoWidth !== 'number' || typeof video.videoHeight !== 'number') return false;
      if ((video.videoWidth > 0 && video.videoHeight > 0) || !(Number(video.duration) > 0)) return false;
      runtimeHevcFallbackTriggered = true;
      if (Number(video.currentTime) > 0) pendingResumeSec = Number(video.currentTime);
      isBuffering.value = true;
      reportClientLog('WARN', '检测到视频画面尺寸为 0x0，当前环境可能不支持 HEVC 解码，自动切换至兼容片源或转码播放');
      hevcSupported.value = false;
      prefetchedMediaVid = '';
      if (typeof nextTick === 'function') {
        nextTick(() => {
          videoEl.value?.play?.().catch(() => {});
        });
      }
      return true;
    }

    function onCanPlay(event) {
      if (event && event.target !== videoEl.value) return;
      if (checkVideoDimensionsFallback(videoEl.value)) return;
      isBuffering.value = false;
      if (videoEl.value?.videoWidth && videoEl.value?.videoHeight) {
        videoResolution.value = {
          width: videoEl.value.videoWidth,
          height: videoEl.value.videoHeight
        };
      }
      // 浏览器偶发自行重载同一个视频资源后会停在 paused/首帧，此时继续尝试恢复播放，避免永久卡在“正在加载视频”。
      if (isPlaying.value && videoEl.value?.paused) attemptAutoplay(videoEl.value);
    }

    function onPause(event) {
      if (event && event.target !== videoEl.value) return;
      isPlaying.value = false;
      danmakuEngine?.pause?.();
      if (navigator.mediaSession) navigator.mediaSession.playbackState = 'paused';
      saveProgressNow();
      // 自动连播切集间隙旧 video 可能触发 pause，锁存在期间不唤醒控件。
      if (!autoAdvanceControlsLocked) setControlsHidden(false);
      clearTimeout(controlsHideTimer);
    }

    function onLoadedMetadata(event) {
      if (event && event.target !== videoEl.value) return;
      if (videoEl.value) {
        progressReady = true;
        duration.value = videoEl.value.duration || 0;
        if (duration.value > 0) {
          // 元数据到达后交由基于播放进度的看门狗接管，首帧阶段的计时与预算作废。
          initialLoadStartedAt = 0;
          initialLoadRetries = 0;
          initialLoadNotified = false;
          lastBufferedEnd = 0;
          lastProgressAt = Date.now();
        }
        if (videoEl.value.videoWidth && videoEl.value.videoHeight) {
          videoResolution.value = {
            width: videoEl.value.videoWidth,
            height: videoEl.value.videoHeight
          };
        }
        videoEl.value.volume = Number(volume.value);
        videoEl.value.muted = isMuted.value;
        if (navigator.mediaSession && typeof MediaMetadata !== 'undefined') {
          navigator.mediaSession.metadata = new MediaMetadata({ title: `${activeSeries.value?.series_title || ''} · 第 ${activeEpisodeIndex.value} 集`, artist: '红果开源播放器' });
        }
        reportClientLog('INFO', `视频元数据解析就绪: 《${activeSeries.value?.series_title || ''}》 第 ${activeEpisodeIndex.value} 集, 时长=${formatTime(duration.value)}, 画面=${videoEl.value.videoWidth || 0}x${videoEl.value.videoHeight || 0}`);
        videoEl.value.playbackRate = parseFloat(playbackRate.value);
        if (commentDanmakuSource.length) rebuildDanmakuPool();
        if (pendingResumeSec > 0 && pendingResumeSec < duration.value) {
          try {
            videoEl.value.currentTime = pendingResumeSec;
            danmakuEngine?.seek?.();
          } catch (e) {
            console.warn('恢复历史播放位置失败:', e);
          }
        }
        pendingResumeSec = 0;
        if (isPlaying.value && videoEl.value.paused) attemptAutoplay(videoEl.value);
      }
    }

    function maybePrefetchNextMedia(remaining) {
      if (flowImmersive.value) return;
      if (viewMode.value !== 'theater' || !isPlaying.value || loadingSeries.value) return;
      const shouldPrefetch = currentTime.value >= 2 || (Number.isFinite(remaining) && remaining > 0 && remaining <= 45);
      if (!shouldPrefetch) return;
      const count = Math.max(1, Math.min(6, Number(prefetchNext.value) || 2));
      const query = buildMediaQuery();
      for (let offset = 1; offset <= count; offset += 1) {
        const next = activeEpisodes.value.find(ep => ep.vid_index === activeEpisodeIndex.value + offset);
        const vid = next?.vid ? String(next.vid) : '';
        const key = `${activeSeries.value?.series_id || ''}:${vid}:${videoQuality.value}`;
        if (!vid || prefetchedMediaVids.has(key)) continue;
        prefetchedMediaVids.add(key);
        fetch(`/api/prefetch-media/${encodeURIComponent(vid)}${query}`, { method: 'POST' })
          .then(res => { if (res && !res.ok) prefetchedMediaVids.delete(key); })
          .catch(() => prefetchedMediaVids.delete(key));
      }
    }

    function onTimeUpdate(event) {
      if (isScrubbing.value) return;
      if (event && event.target !== videoEl.value) return;
      if (videoEl.value) {
        currentTime.value = videoEl.value.currentTime || 0;
        notePlaybackProgress();
        const rate = Number(videoEl.value.playbackRate) || 1;
        const remaining = (duration.value - currentTime.value) / rate;
        maybePrefetchNextMedia(remaining);
        if (!flowImmersive.value && isPlaying.value && Number.isFinite(remaining) && remaining > 0 && remaining <= 45 && Date.now() - lastNearEndPrefetch >= 20000) {
          const next = activeEpisodes.value.find(ep => ep.vid_index === activeEpisodeIndex.value + 1);
          if (next?.vid) {
            lastNearEndPrefetch = Date.now();
            const query = buildMediaQuery();
            fetch(`/api/prefetch/${encodeURIComponent(next.vid)}${query}`, { method: 'POST' }).catch(() => {});
          }
        }
        // 计算缓冲进度
        if (videoEl.value.buffered.length > 0 && duration.value > 0) {
          const bufferedEnd = videoEl.value.buffered.end(videoEl.value.buffered.length - 1);
          bufferedPercent.value = Math.min(100, (bufferedEnd / duration.value) * 100);
        }
      }
    }

    function onEnded(event) {
      if (event && event.target !== videoEl.value) return;
      // 本集已自然播完，清除该集续播进度，下次切回从头播放
      clearEpisodeProgress(activeSeries.value?.series_id, activeEpisodeIndex.value);
      console.log('[Player] 本集播放完成，正在无感自动切入下一集...');
      // 仅当确实存在下一集时才上锁；末集保持原行为，避免遗留状态影响后续手动播放。
      const hasNext = activeEpisodes.value.some(ep => ep.vid_index === activeEpisodeIndex.value + 1);
      // 自动播放流主页只播当前这一集（第一集或恢复后的当前集）：播完自动进入详情页继续播放
      if (flowImmersive.value && autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value)) {
        // 首页自动流起播的当前集不写历史；进入详情页后从下一集开始记录（与手机端一致）
        enterFlowDetail({ autoPlay: false, recordHistory: false });
        if (hasNext) {
          lockControlsForAutoAdvance();
          playNextEpisode({ skipPreviousProgressSave: true });
          return;
        }
        playNextSeasonOrSeriesFlow({ fallbackSeries: true, skipPreviousProgressSave: true });
        return;
      }
      if (hasNext) {
        lockControlsForAutoAdvance();
        playNextEpisode({ skipPreviousProgressSave: true });
        return;
      }
      // 「已上线」预约剧看完最后一集后，自动从已上线取消预约并移除卡片
      const finishedSeriesId = String(activeSeries.value?.series_id || '');
      if (finishedSeriesId && activeOnlineReservationId === finishedSeriesId) {
        autoCancelOnlineReservation(finishedSeriesId, activeOnlineReservationItemId);
      }
      // 普通详情页/自动流/随机模式播完最后一集，统一按原规则续播
      continueAfterLastEpisode({ fromEnded: true });
    }

    async function onVideoError(e) {
      isBuffering.value = false;
      flowSwitching.value = false;
      if (e?.target && e.target !== videoEl.value) return;
      if (loadingSeries.value) return;
      if (bytevc2Session && bytevc2Fallback) { bytevc2Fallback(); return; }
      const code = videoEl.value?.error?.code;
      const message = videoEl.value?.error?.message || '';
      if (bytevc2FallbackActive) {
        reportClientLog('ERROR', `ByteVC2 完整转换播放失败: code=${code}, message=${message}`);
        videoErrorMessage.value = 'ByteVC2 视频转换或播放失败，请重试本集';
        return;
      }
      if (code !== 4) reportClientLog('ERROR', `播放器解码/渲染报错: code=${code}, message=${message}`);
      if (code === 3) {
        videoErrorMessage.value = '视频解码失败；请重试或更换分集，Windows 用户请确认已安装 HEVC 视频扩展';
      } else if (code === 4) {
        videoErrorMessage.value = '视频源加载或格式异常；请检查网络/代理设置，或重试切换分集';
        const streamUrl = currentStreamUrl.value;
        const currentEpIndex = activeEpisodeIndex.value;
        if (streamUrl) {
          try {
            const probeRes = await fetch(streamUrl, {
              method: 'GET',
              headers: { Range: 'bytes=0-0' }
            });
            if (!probeRes.ok && activeEpisodeIndex.value === currentEpIndex) {
              const errData = await probeRes.json().catch(() => null);
              if (activeEpisodeIndex.value !== currentEpIndex || currentStreamUrl.value !== streamUrl) return;
              if (errData?.code !== 'BYTEVC2_PROGRESSIVE') reportClientLog('ERROR', `播放器解码/渲染报错: code=${code}, message=${message}`);
              if (errData?.code === 'BYTEVC2_PROGRESSIVE' && window.Bytevc2Stream?.supported() && Number(errData.duration) > 0) {
                videoErrorMessage.value = '';
                isBuffering.value = true;
                const video = videoEl.value;
                const progressiveUrl = streamUrl.replace(/([?&])mse=1(?=&|$)/, '$1mse=stream');
                bytevc2Session?.stop();
                bytevc2Fallback = () => {
                  if (video !== videoEl.value || currentStreamUrl.value !== streamUrl) return;
                  reportClientLog('WARN', 'ByteVC2 分片播放失败，回退至完整转换');
                  const position = video.currentTime || 0;
                  pendingResumeSec = position;
                  bytevc2Session?.stop();
                  bytevc2Session = null;
                  bytevc2Fallback = null;
                  bytevc2FallbackActive = true;
                  video.src = streamUrl.replace(/([?&])mse=1(?=&|$)/, '$1mse=buffered');
                  video.load();
                  if (isPageHidden()) overlayPausedVideoWasPlaying = true;
                  else video.play().catch(() => {});
                };
                try {
                  bytevc2Session = window.Bytevc2Stream.start(video, progressiveUrl, Number(errData.duration), bytevc2Fallback);
                } catch (_) { bytevc2Fallback(); return; }
                if (isPageHidden()) overlayPausedVideoWasPlaying = true;
                else video.play().catch(() => {});
              } else if (errData?.code === 'EMPTY_RESPONSE' || /返回空响应/.test(errData?.error || '')) {
                videoErrorMessage.value = '上游接口返回空响应，可能是当前设备鉴权受限；请稍后重试';
              } else if (errData?.code === 'RATE_LIMIT_COOLDOWN' || /风控冷却/.test(errData?.error || '')) {
                // 上游限流是按设备/通道维度的 60s 窗口，换设备或反复切集会制造新请求、延长限流。
                // 提示用户等待自动恢复，而不是诱导其狂点重试。
                videoErrorMessage.value = '上游风控冷却中，约 1 分钟后自动恢复；请稍候，期间不必反复换设备或切换分集';
              } else if (errData?.code === 'DEVICE_REGISTRATION_FAILED' || /匿名播放设备注册失败|ERR_NETWORK/i.test(errData?.error || '')) {
                videoErrorMessage.value = '播放设备注册受阻（ERR_NETWORK）；请检查网络连接、代理软件（Clash/去广告规则）或 DNS 设置';
                reportClientLog('WARN', '播放器源探测提示: 设备注册受阻（ERR_NETWORK），已展示网络/代理排查指引');
              } else if (errData?.code === 'SECURITY_BLOCKED') {
                videoErrorMessage.value = '视频源地址未通过安全检查；请切换分集重试';
              } else if (errData?.code === 'UNSUPPORTED_BYTEVC2') {
                videoErrorMessage.value = '本集使用 ByteVC2 编码，当前播放器暂不支持';
              } else if (errData?.code === 'UNSUPPORTED_HEVC') {
                videoErrorMessage.value = errData.error || '当前设备不支持 HEVC (H.265) 硬件解码，且本集暂无兼容片源';
              } else if (errData?.code === 'BYTEVC2_TRANSCODER_UNAVAILABLE' || errData?.code === 'BYTEVC2_TRANSCODE_FAILED') {
                videoErrorMessage.value = errData.error || 'ByteVC2 视频转换失败，请重试';
              } else if (errData?.code === 'CDN_REDIRECT') {
                if (cdnRedirectRetries < CDN_REDIRECT_MAX_RETRIES) {
                  cdnRedirectRetries++;
                  reportClientLog('WARN', `片源地址跳转(302)，自动刷新重试 ${cdnRedirectRetries}/${CDN_REDIRECT_MAX_RETRIES}`);
                  reloadCurrentStream();
                } else {
                  videoErrorMessage.value = '片源地址跳转异常，自动重试未恢复；请点击“重试本集”或切换分集';
                }
              } else if (errData?.error) {
                videoErrorMessage.value = `${errData.error}；请检查网络或重试切换分集`;
              }
            } else if (probeRes.ok && activeEpisodeIndex.value === currentEpIndex) {
              reportClientLog('ERROR', `播放器解码/渲染报错: code=${code}, message=${message}`);
            }
          } catch (_) {
            if (activeEpisodeIndex.value === currentEpIndex && typeof navigator !== 'undefined' && navigator.onLine === false) {
              videoErrorMessage.value = '网络连接已断开，请检查网络设置后重试';
            }
          }
        }
      } else if (code === 2) {
        videoErrorMessage.value = '视频流读取中断（网络或取流异常）；请点击“重试本集”或切换分集';
      } else {
        videoErrorMessage.value = '视频加载失败，请检查网络后重试';
      }
    }

    function notePlaybackProgress() {
      const t = Number(videoEl.value?.currentTime) || 0;
      if (t > lastProgressSec + 0.05) {
        lastProgressSec = t;
        lastProgressAt = Date.now();
        stallRetries = 0;
        stallNotified = false;
      } else if (lastProgressAt === 0) {
        lastProgressAt = Date.now();
      }
    }

    function resetStallWatchdog() {
      lastProgressAt = 0;
      lastProgressSec = 0;
      lastBufferedEnd = 0;
      stallRetries = 0;
      stallNotified = false;
      initialLoadRetries = 0;
      initialLoadNotified = false;
      initialLoadStartedAt = Date.now();
      cdnRedirectRetries = 0;
    }

    function checkPlaybackStall() {
      if (viewMode.value !== 'theater' || !isPlaying.value || isScrubbing.value || videoErrorMessage.value || loadingSeries.value) return;
      const video = videoEl.value;
      if (!video || bytevc2Session || bytevc2FallbackActive) return;

      // 首帧加载阶段：loadedmetadata 尚未到达，duration 仍为 0，无法用播放进度判断停滞。
      if (!Number.isFinite(duration.value) || duration.value <= 0) {
        if (!initialLoadStartedAt) return;
        const waitedMs = Date.now() - initialLoadStartedAt;
        if (waitedMs < INITIAL_LOAD_TIMEOUT_MS) return;
        let bufferedEnd = 0;
        try {
          if (video.buffered && video.buffered.length > 0) {
            bufferedEnd = Number(video.buffered.end(video.buffered.length - 1)) || 0;
          }
        } catch (_) {}
        if (bufferedEnd > lastBufferedEnd + 0.5) {
          lastBufferedEnd = bufferedEnd;
          initialLoadStartedAt = Date.now();
          return;
        }
        const context = `phase=initial, ep=${activeEpisodeIndex.value}, buffered=${bufferedEnd.toFixed(1)}, `
          + `readyState=${video.readyState ?? 'n/a'}, networkState=${video.networkState ?? 'n/a'}, `
          + `err=${video.error?.code ?? 'none'}, duration=${duration.value}, waitedMs=${waitedMs}`;
        if (initialLoadRetries >= INITIAL_LOAD_MAX_RETRIES) {
          if (!initialLoadNotified) {
            initialLoadNotified = true;
            reportClientLog('ERROR', `首帧加载停滞，自动重试已达上限，停止重试: ${context}`);
            videoErrorMessage.value = '视频长时间无法加载，自动重试未恢复；请点击“重试本集”或切换分集';
          }
          return;
        }
        initialLoadRetries++;
        reportClientLog('WARN', `首帧加载停滞，自动重试 ${initialLoadRetries}/${INITIAL_LOAD_MAX_RETRIES}: ${context}`);
        showOSD(`视频加载停滞，自动重试 ${initialLoadRetries}/${INITIAL_LOAD_MAX_RETRIES}`);
        initialLoadStartedAt = Date.now();
        reloadCurrentStream();
        return;
      }

      if (video.paused) {
        // 期望在播放却处于 paused（例如浏览器重载资源后没有重新起播）：超时后尝试重新播放。
        if (isPlaying.value && !document.hidden && lastProgressAt > 0) {
          const pausedMs = Date.now() - lastProgressAt;
          if (pausedMs >= STALL_TIMEOUT_MS) {
            lastProgressAt = Date.now();
            attemptAutoplay(video);
          }
        }
        return;
      }
      const stalledMs = Date.now() - lastProgressAt;
      if (lastProgressAt === 0 || stalledMs < STALL_TIMEOUT_MS) return;
      // 缓冲末端仍在增长时属于正常慢速加载，不触发重试；缓冲不动且进度不动才是卡死。
      let bufferedEnd = 0;
      try {
        if (video.buffered && video.buffered.length > 0) {
          bufferedEnd = Number(video.buffered.end(video.buffered.length - 1)) || 0;
        }
      } catch (_) {}
      if (bufferedEnd > lastBufferedEnd + 0.5) {
        lastBufferedEnd = bufferedEnd;
        lastProgressAt = Date.now();
        return;
      }
      const position = Number(video.currentTime) || 0;
      const context = `ep=${activeEpisodeIndex.value}, pos=${position.toFixed(1)}/${Number(duration.value).toFixed(1)}, buffered=${bufferedEnd.toFixed(1)}, readyState=${video.readyState ?? 'n/a'}, networkState=${video.networkState ?? 'n/a'}, err=${video.error?.code ?? 'none'}, stalledMs=${stalledMs}`;
      if (stallRetries >= STALL_MAX_RETRIES) {
        if (!stallNotified) {
          stallNotified = true;
          reportClientLog('ERROR', `播放停滞，自动重试已达上限，停止重试: ${context}`);
          videoErrorMessage.value = '播放长时间停滞，自动重试未恢复；请点击“重试本集”或切换分集';
        }
        return;
      }
      stallRetries++;
      reportClientLog('WARN', `播放停滞，自动重试 ${stallRetries}/${STALL_MAX_RETRIES}: ${context}`);
      showOSD(`播放停滞，自动重试 ${stallRetries}/${STALL_MAX_RETRIES}`);
      lastProgressAt = Date.now();
      lastProgressSec = position;
      if (position > 0) pendingResumeSec = position;
      reloadCurrentStream();
    }

    function reloadCurrentStream() {
      bytevc2Session?.stop();
      bytevc2Session = null;
      bytevc2Fallback = null;
      bytevc2FallbackActive = false;
      videoErrorMessage.value = '';
      lastSeekTarget = null;
      streamRefreshTick.value++;
      if (videoEl.value) {
        videoEl.value.load();
        attemptAutoplay(videoEl.value);
      }
    }

    function retryCurrentEpisode() {
      if (activeEpisodes.value.length === 0 && lastRequestedDrama) {
        return openTheater(lastRequestedDrama);
      }
      resetStallWatchdog();
      reloadCurrentStream();
    }

    // ================= 辅助工具方法 =================

    function formatTime(seconds) {
      const s = Math.floor(seconds || 0);
      const m = Math.floor(s / 60);
      const rem = s % 60;
      return `${String(m).padStart(2, '0')}:${String(rem).padStart(2, '0')}`;
    }

    function markWatched(index) {
      if (!activeSeries.value) return;
      const idx = Number(index) || 0;
      if (idx <= 0) return;
      const sid = activeSeries.value.series_id;
      const next = new Set(watchedMap.value.get(sid) || []);
      if (next.has(idx)) return;
      next.add(idx);
      const map = new Map(watchedMap.value);
      map.set(sid, next);
      watchedMap.value = map;
    }

    // 首页推荐流自动起播/自动连播不记入已看；主动打开播放页、点击选集、普通连播计入
    function shouldMarkWatchedNow() {
      return !(autoFlowActive.value && !flowDetailOpen.value);
    }

    function isEpisodeWatched(index) {
      if (!activeSeries.value) return false;
      const set = watchedMap.value.get(activeSeries.value.series_id);
      return set ? set.has(index) : false;
    }

    function saveProgressNow(options = {}) {
      if (!activeSeries.value || !progressReady || viewMode.value !== 'theater') return;
      // 首页自动流画布（对应手机端 playContext == HOME）：不写历史、不上报、不计已看
      if (flowImmersive.value) return;
      const curEp = activeEpisodes.value.find(e => e.vid_index === activeEpisodeIndex.value);
      const progressPayload = {
        series_id: activeSeries.value.series_id,
        series_title: activeSeries.value.series_title,
        cover: activeSeries.value.cover,
        episode_index: activeEpisodeIndex.value,
        vid: curEp?.vid || '',
        position_sec: currentTime.value,
        duration_sec: duration.value,
        episode_count: activeEpisodes.value.length || Number(activeSeries.value.total) || activeEpisodeIndex.value,
        watched_indexes: [...(watchedMap.value.get(activeSeries.value.series_id) || [])]
      };
      // 与手机端 saveProgress 一致：第一集尚未产生进度时不写入/上报
      if (!(Number(progressPayload.position_sec) > 0) && Number(progressPayload.episode_index) <= 1) return;
      rememberEpisodeProgress(
        progressPayload.series_id,
        progressPayload.episode_index,
        progressPayload.position_sec,
        progressPayload.duration_sec
      );
      const periodicSave = options?.periodic === true;
      if (periodicSave && progressSavePending) {
        if (account.value) {
          updateAccountHistoryCacheProgress(progressPayload);
          syncAccountProgress(progressPayload, true);
        }
        return;
      }
      const body = JSON.stringify({
        series_id: progressPayload.series_id,
        series_title: progressPayload.series_title,
        cover: progressPayload.cover,
        episode_index: progressPayload.episode_index,
        vid: progressPayload.vid,
        position_sec: progressPayload.position_sec,
        duration_sec: progressPayload.duration_sec,
        episode_count: progressPayload.episode_count,
        watched_indexes: progressPayload.watched_indexes,
        cloud_synced: true
      });
      const headers = accountAuthHeaders({ 'Content-Type': 'application/json' });
      const send = useKeepalive => fetch('/api/progress', {
        keepalive: useKeepalive,
        method: 'POST',
        headers,
        body
      }).then(async response => {
        if (!response.ok) {
          let detail = '';
          try {
            const payload = await response.json();
            if (payload && typeof payload.error === 'string' && payload.error) detail = payload.error;
          } catch (_) {}
          throw new Error(detail || `请求失败 (${response.status})`);
        }
      });
      progressSavePending = true;
      // 周期保存不带 keepalive（避免 keepalive 请求限额/并发问题），失败静默等下一次；非周期失败用普通请求重试一次。
      send(!periodicSave)
        .catch(err => {
          if (periodicSave) return;
          return send(false).catch(err2 => notify(`观看进度保存失败：${err2?.message || err?.message || '网络异常，请稍后重试'}`));
        })
        .finally(() => { progressSavePending = false; });
      if (account.value) {
        updateAccountHistoryCacheProgress(progressPayload);
        syncAccountProgress(progressPayload, options?.periodic === true);
      }
    }

    let lastOpenHistoryKey = '';
    let lastOpenHistoryAt = 0;
    // 打开播放页/切换剧集时立即写入并上报一次历史（对齐手机端 recordOpenedHistory，不依赖是否已有播放进度）
    function recordOpenedHistoryNow(options = {}) {
      if (!activeSeries.value || viewMode.value !== 'theater') return;
      // 首页自动流画布不记录
      if (flowImmersive.value) return;
      const seriesId = String(activeSeries.value.series_id || '');
      const episodeIndex = Number(activeEpisodeIndex.value) || 0;
      if (!seriesId || episodeIndex <= 0) return;
      const curEp = activeEpisodes.value.find(e => e.vid_index === episodeIndex);
      if (shouldMarkWatchedNow()) markWatched(episodeIndex);
      const payload = {
        series_id: seriesId,
        series_title: activeSeries.value.series_title || '',
        cover: activeSeries.value.cover || '',
        episode_index: episodeIndex,
        vid: curEp?.vid || '',
        position_sec: Math.max(0, Number(options.positionSec ?? currentTime.value) || 0),
        duration_sec: Math.max(0, Number(options.durationSec) || 0),
        episode_count: activeEpisodes.value.length || Number(activeSeries.value.total) || episodeIndex,
        watched_indexes: [...(watchedMap.value.get(seriesId) || [])]
      };
      // 本地历史立即写入（不触发服务端再上报云端，云端由下方单独节流上报）
      const headers = accountAuthHeaders({ 'Content-Type': 'application/json' });
      fetch('/api/progress', {
        method: 'POST',
        headers,
        body: JSON.stringify({
          series_id: payload.series_id,
          series_title: payload.series_title,
          cover: payload.cover,
          episode_index: payload.episode_index,
          vid: payload.vid,
          position_sec: payload.position_sec,
          duration_sec: payload.duration_sec,
          episode_count: payload.episode_count,
          watched_indexes: payload.watched_indexes,
          cloud_synced: true,
        }),
      }).catch(() => {});
      if (account.value) {
        updateAccountHistoryCacheProgress(payload);
        const now = Date.now();
        const key = `${payload.series_id}:${payload.episode_index}:${payload.position_sec}`;
        if (key !== lastOpenHistoryKey || now - lastOpenHistoryAt >= 1500) {
          lastOpenHistoryKey = key;
          lastOpenHistoryAt = now;
          syncAccountProgress(payload, false);
        }
      }
    }

    function onImageError(e) {
      e.target.src = 'data:image/svg+xml,<svg xmlns="http://www.w3.org/2000/svg" width="300" height="400" viewBox="0 0 300 400"><rect fill="%23222" width="100%" height="100%"/><text fill="%23777" font-size="20" font-family="sans-serif" x="50%" y="50%" text-anchor="middle">暂无封面</text></svg>';
    }

    // ================= 键盘快捷键监听与焦点管理 =================

    // 左右方向键：点按快退/快进 10 秒；按住约 0.3 秒进入 3 倍速（右=3 倍速播放，左=3 倍速后退），松开恢复。
    const ARROW_HOLD_DELAY_MS = 300;
    const ARROW_HOLD_RATE = 3;
    const ARROW_TAP_SEEK_SECONDS = 10;
    const isFastForwardHold = ref(false);
    const holdRate = ref(0);
    let arrowHoldTimer = null;
    let arrowRewindTimer = null;
    let arrowHoldDir = null;
    let arrowHoldActive = false;
    let arrowKeyDownTracked = false;
    let arrowRewindLastAt = 0;

    function isArrowRight(e) {
      return e?.code === 'ArrowRight' || e?.key === 'ArrowRight';
    }
    function isArrowLeft(e) {
      return e?.code === 'ArrowLeft' || e?.key === 'ArrowLeft';
    }

    function restoreHoldRate() {
      if (videoEl.value) videoEl.value.playbackRate = Number(playbackRate.value) || 1;
    }

    function stopArrowRewind() {
      if (arrowRewindTimer !== null) {
        clearInterval(arrowRewindTimer);
        arrowRewindTimer = null;
      }
    }

    function cancelArrowHold() {
      if (arrowHoldTimer !== null) {
        clearTimeout(arrowHoldTimer);
        arrowHoldTimer = null;
      }
      stopArrowRewind();
      const wasActive = arrowHoldActive;
      const dir = arrowHoldDir;
      arrowHoldActive = false;
      arrowHoldDir = null;
      arrowKeyDownTracked = false;
      isFastForwardHold.value = false;
      holdRate.value = 0;
      return { active: wasActive, dir };
    }

    // 兼容退出播放/切集/切走窗口等场景的强制复位（不触发点按快进快退）
    function releaseRightHold() {
      const { active, dir } = cancelArrowHold();
      if (active && dir === 'right') restoreHoldRate();
    }

    function beginArrowHold(dir) {
      if (arrowKeyDownTracked) return;
      arrowKeyDownTracked = true;
      arrowHoldDir = dir;
      arrowHoldTimer = setTimeout(() => {
        arrowHoldTimer = null;
        if (!arrowKeyDownTracked) return;
        arrowHoldActive = true;
        isFastForwardHold.value = true;
        holdRate.value = ARROW_HOLD_RATE;
        if (dir === 'right') {
          if (videoEl.value) videoEl.value.playbackRate = ARROW_HOLD_RATE;
          showOSD('3 倍速播放 · 松开恢复');
        } else {
          showOSD('3 倍速后退 · 松开恢复');
          arrowRewindLastAt = Date.now();
          arrowRewindTimer = setInterval(() => {
            if (!arrowHoldActive || arrowHoldDir !== 'left') return;
            const now = Date.now();
            const dt = Math.max(0, Math.min(0.5, (now - arrowRewindLastAt) / 1000));
            arrowRewindLastAt = now;
            const playing = Boolean(videoEl.value && !videoEl.value.paused);
            const userRate = Number(playbackRate.value) || 1;
            seekByDelta(-(ARROW_HOLD_RATE + (playing ? userRate : 0)) * dt);
          }, 100);
        }
      }, ARROW_HOLD_DELAY_MS);
    }

    function handleKeyUp(e) {
      // 只处理被本播放器接管的左右方向键；输入框等场景忽略 keydown 后不能被 keyup 误触发。
      if (!arrowKeyDownTracked || !arrowHoldDir) return;
      const dir = arrowHoldDir;
      if ((dir === 'right' && !isArrowRight(e)) || (dir === 'left' && !isArrowLeft(e))) return;
      const { active } = cancelArrowHold();
      if (active) {
        if (dir === 'right') restoreHoldRate();
        showOSD('已恢复正常速度');
        return;
      }
      if (dir === 'right') {
        seekByDelta(ARROW_TAP_SEEK_SECONDS);
        showOSD(`快进 ${ARROW_TAP_SEEK_SECONDS} 秒`);
      } else {
        seekByDelta(-ARROW_TAP_SEEK_SECONDS);
        showOSD(`快退 ${ARROW_TAP_SEEK_SECONDS} 秒`);
      }
    }

    function closePlayerPopupsOutside(target) {
      const closest = selector => target?.closest?.(selector);
      if (showDanmakuSettings.value && !closest('.danmaku-control')) showDanmakuSettings.value = false;
      if (showSpeedMenu.value && !closest('.speed-selector')) showSpeedMenu.value = false;
      if (showQualityMenu.value && !closest('.quality-selector')) showQualityMenu.value = false;
      if (showVolumeSlider.value && !closest('.volume-box') && !closest('.volume-popup')) closeVolumePopup();
    }

    function handleWindowBlur() {
      // 切走窗口时可能收不到 keyup，必须兜底恢复倍速/停止快退。
      releaseRightHold();
      // 弹幕设置 / 倍速 / 清晰度 / 音量弹窗：切到浏览器外或其他窗口操作时立即关闭
      closePlayerPopupsOutside(null);
    }

    function isPageHidden() {
      return typeof document !== 'undefined' &&
        (document.visibilityState === 'hidden' || document.hidden === true);
    }

    function handleVisibilityChange() {
      if (isPageHidden()) {
        closePlayerPopupsOutside(null);
        // 切到后台立即暂停播放；只有切后台前正在播放时，回到前台才恢复
        applyPlaybackPauseState('background', true);
      } else {
        applyPlaybackPauseState('background', false);
        // 浏览器从后台切回前台时重新触发一次更新检测，刷新菜单红点状态。
        checkForUpdate();
        retryPendingAutoCancels();
      }
    }

    function keepPlayerFocus() {
      if (viewMode.value !== 'theater') return;
      const container = document.querySelector?.('.player-container');
      if (container && document.activeElement !== container) {
        container.focus?.({ preventScroll: true });
      }
    }

    function isTextEditingTarget(target) {
      if (!target) return false;
      if (target.isContentEditable) return true;
      const tag = target.tagName;
      if (tag === 'TEXTAREA') return true;
      if (tag === 'INPUT' && !['range', 'checkbox', 'radio', 'button'].includes(target.type)) return true;
      return false;
    }

    const canSaveFrames = typeof window.saveFrameBurst === 'function';
    let capturing = false;
    async function captureFrames() {
      if (capturing) return;
      const video = videoEl.value;
      if (!video?.videoWidth || !video.videoHeight || video.readyState < 2 || video.seeking) {
        notify('画面尚未就绪，请稍后再试');
        return;
      }
      const episode = activeEpisodeIndex.value;
      // MediaSource 的 blob URL 不能重复读取，改用对应的分片 MP4 地址。
      const url = bytevc2Session
        ? currentStreamUrl.value.replace(/([?&])mse=1(?=&|$)/, '$1mse=stream')
        : video.currentSrc;
      capturing = true;
      try {
        notify('正在连拍…');
        const frames = await window.captureFrameBurst(video, url);
        const count = await window.saveFrameBurst(episode, frames);
        notify(`已保存 ${count} 张到「图片/hongguo」`);
      } catch (error) {
        console.error('连拍失败', error);
        notify('连拍失败，请检查图片目录权限和磁盘空间');
      } finally {
        capturing = false;
      }
    }

    function handleKeyDown(e) {
      handleFlowHomeUserActivity();
      if (e.code === 'Escape' || e.key === 'Escape') {
        if (upcomingNextSeason.value) { e.preventDefault?.(); dismissUpcomingNextSeason(); return; }
        if (showDanmakuSettings.value) { e.preventDefault?.(); showDanmakuSettings.value = false; return; }
        if (showSpeedMenu.value) { e.preventDefault?.(); showSpeedMenu.value = false; return; }
        if (showQualityMenu.value) { e.preventDefault?.(); showQualityMenu.value = false; return; }
        if (showVolumeSlider.value) { e.preventDefault?.(); closeVolumePopup(); return; }
      }
      closePlayerPopupsOutside(e?.target);
      if (isTextEditingTarget(e.target)) return;
      if (e.target?.tagName === 'SELECT') return;

      if ((e.code === 'Escape' || e.key === 'Escape') && commentImagePreview.value) { commentImagePreview.value = ''; e.preventDefault(); return; }
      if (e.code === 'Escape' || e.key === 'Escape') {
        if (showSearchInput.value) {
          e.preventDefault();
          closeSearchInput();
          return;
        }
        if (showAppMenu.value) {
          e.preventDefault();
          closeAppMenu();
          return;
        }
        if (showDeviceModal.value) {
          // 已登录设备弹窗只允许点击右上角 X 关闭
          e.preventDefault();
          return;
        }
        if (showAccountModal.value) {
          e.preventDefault();
          closeAccountModal();
          return;
        }
        if (showShortcutsModal.value) {
          e.preventDefault();
          closeShortcutsModal();
          return;
        }
        if (showSoftwareUpdateModal.value) {
          e.preventDefault();
          closeSoftwareUpdateModal();
          return;
        }
        if (showDownloadModal.value) {
          e.preventDefault();
          closeDownloadModal();
          return;
        }
        if (showDisclaimerModal.value) {
          e.preventDefault();
          closeDisclaimerModal();
          return;
        }
        if (showAboutModal.value) {
          e.preventDefault();
          closeAboutModal();
          return;
        }
        if (showDramaDetailModal.value) {
          e.preventDefault();
          closeDramaDetail();
          return;
        }
        if (showSeasonsModal.value) {
          e.preventDefault();
          closeSeasonsModal();
          return;
        }
        if (activeActor.value) {
          e.preventDefault();
          closeActorDetail();
          return;
        }
      }

      if (viewMode.value === 'theater' && upcomingNextSeason.value) {
        const upKey = e.code === 'ArrowUp' || e.code === 'PageUp' || e.key === 'ArrowUp' || e.key === 'PageUp';
        const downKey = e.code === 'ArrowDown' || e.code === 'PageDown' || e.key === 'ArrowDown' || e.key === 'PageDown';
        if (upKey || downKey) {
          e.preventDefault?.();
          e.target?.blur?.();
          const now = Date.now();
          if (now < upcomingLayerNavLockUntil) return;
          upcomingLayerNavLockUntil = now + 220;
          if (downKey) advancePastUpcomingNextSeason();
          else returnFromUpcomingNextSeasonToLastEpisode();
          return;
        }
      }
      if (viewMode.value === 'theater') {
        const isEnterKey = e.code === 'Enter' || e.key === 'Enter' || e.code === 'NumpadEnter';
        if (isEnterKey && flowImmersive.value) {
          e.preventDefault();
          e.target?.blur?.();
          enterFlowDetail();
          return;
        }
        if (canSaveFrames && e.key?.toLowerCase() === 'p') {
          if (e.ctrlKey || e.metaKey || e.altKey || e.shiftKey || e.isComposing || e.repeat ||
              showAppMenu.value || showShortcutsModal.value || showAboutModal.value ||
              showDramaDetailModal.value || showSeasonsModal.value || activeActor.value) return;
          e.preventDefault();
          captureFrames();
          return;
        }
        unlockControls();
        resetControlsTimer();
        const isSpace = e.code === 'Space' || e.key === ' ' || e.key === 'Spacebar' || e.key?.toLowerCase() === 'k';
        if (isSpace || isEnterKey) {
          e.preventDefault();
          e.target?.blur?.();
          togglePlay();
          showOSD(videoEl.value?.paused ? '已暂停' : '继续播放');
        } else if (e.code === 'ArrowUp' || e.code === 'PageUp' || e.key === 'ArrowUp' || e.key === 'PageUp') {
          e.preventDefault();
          e.target?.blur?.();
          const now = Date.now();
          if (e.repeat && now - verticalNavLastAt < 220) return;
          verticalNavLastAt = now;
          if (flowImmersive.value && autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value)) {
            playPrevSeriesFlow();
          } else {
            playPrevDetailEpisode();
          }
        } else if (e.code === 'ArrowDown' || e.code === 'PageDown' || e.key === 'ArrowDown' || e.key === 'PageDown') {
          e.preventDefault();
          e.target?.blur?.();
          const now = Date.now();
          if (e.repeat && now - verticalNavLastAt < 220) return;
          verticalNavLastAt = now;
          if (flowImmersive.value && autoFlowActive.value && AUTO_FLOW_TABS.includes(currentTab.value)) {
            playNextSeriesFlow();
          } else {
            playNextDetailEpisode();
          }
        } else if (isArrowLeft(e)) {
          e.preventDefault();
          beginArrowHold('left');
        } else if (isArrowRight(e)) {
          e.preventDefault();
          beginArrowHold('right');
        } else if (e.key?.toLowerCase() === 'm') {
          e.preventDefault();
          toggleMute();
          showOSD(isMuted.value ? '静音' : '开启声音');
        } else if (e.key?.toLowerCase() === 'j') {
          e.preventDefault();
          e.target?.blur?.();
          sidebarOpen.value = !sidebarOpen.value;
          showOSD(sidebarOpen.value ? '显示选集侧栏' : '隐藏选集侧栏');
        } else if (e.key?.toLowerCase() === 'f') {
          e.preventDefault();
          e.target?.blur?.();
          toggleFullscreen();
        } else if (e.code === 'Escape' || e.key === 'Escape') {
          if (document.fullscreenElement) { document.exitFullscreen().catch(console.error); return; }
          if (Date.now() - fullscreenExitAt < 300) return;
          closeTheater();
        }
      }
    }

    function handleGlobalPointerDown(e) {
      handleFlowHomeUserActivity();
      closePlayerPopupsOutside(e?.target);
      if (viewMode.value !== 'theater') return;
      if (isTextEditingTarget(e.target) || e.target?.closest?.('.search-box')) return;
      const btn = e.target?.closest?.('button');
      if (btn) {
        btn.blur?.();
      }
    }

    function handleGlobalFocusIn(e) {
      if (viewMode.value !== 'theater') return;
      if (isTextEditingTarget(e.target) || e.target?.closest?.('.search-box')) return;
      // 避免控制按钮、全屏按钮、选集方块或滑块截留焦点，保持焦点常驻在播放器主体上
      if (e.target?.tagName === 'BUTTON' || (e.target?.tagName === 'INPUT' && e.target.type === 'range') || e.target?.tagName === 'SELECT') {
        e.target.blur?.();
        keepPlayerFocus();
      }
    }

    function handleGlobalClick(e) {
      handleFlowHomeUserActivity();
      closePlayerPopupsOutside(e?.target);
      if (showSearchInput.value && !e.target?.closest?.('.header-search-container')) {
        closeSearchInput();
      }
      if (showAppMenu.value && !e.target?.closest?.('.header-menu-container')) {
        showAppMenu.value = false;
      }
      if (viewMode.value !== 'theater') return;
      if (isTextEditingTarget(e.target) || e.target?.closest?.('.search-box')) return;
      const btn = e.target?.closest?.('button');
      if (btn) {
        btn.blur?.();
      }
      keepPlayerFocus();
    }

    // 画布被搜索面板、设置菜单、登录/设备/说明等弹窗遮挡时暂停视频，关闭恢复后继续播放
    const overlayPauseActive = computed(() => Boolean(
      showSearchInput.value ||
      showAppMenu.value ||
      showAccountModal.value ||
      showDeviceModal.value ||
      showAboutModal.value ||
      showDisclaimerModal.value ||
      showShortcutsModal.value ||
      showSoftwareUpdateModal.value ||
      showDownloadModal.value ||
      showDramaDetailModal.value ||
      showSeasonsModal.value ||
      activeActor.value ||
      activeActorDetail.value
    ));
    watch(overlayPauseActive, active => {
      applyPlaybackPauseState('overlay', active);
    }, { immediate: true });

    onMounted(async () => {
      fetchDeviceInfo();
      await restoreAccount();
      loadAppConfig();
      // 启动时静默检查一次更新；结果供菜单红点与手工检查入口复用。
      checkForUpdate();
      loadPreferences();
      loadSearchHistory();
      let initialTab = currentTab.value;
      try {
        const savedTab = localStorage.getItem(LAST_FLOW_TAB_KEY);
        if (savedTab && AUTO_FLOW_TABS.includes(savedTab)) initialTab = savedTab;
      } catch (_) {}
      if (AUTO_FLOW_TABS.includes(initialTab)) {
        currentTab.value = initialTab;
        startAutoFlow(initialTab);
      } else {
        loadCatalog();
      }
      window.addEventListener('keydown', handleKeyDown);
      window.addEventListener('pointerup', stopDanmakuHold, true);
      window.addEventListener('pointercancel', stopDanmakuHold, true);
      window.addEventListener('blur', stopDanmakuHold);
      window.addEventListener('pointerup', handleGlobalMouseBack, true);
      window.addEventListener('mouseup', handleGlobalMouseBack, true);
      window.addEventListener('auxclick', handleGlobalMouseBack, true);
      window.addEventListener('wheel', handleGlobalWheel, { passive: false });
      window.addEventListener('touchstart', handleGlobalTouchStart, { passive: true });
      window.addEventListener('touchend', handleGlobalTouchEnd, { passive: true });
      window.addEventListener('keyup', handleKeyUp);
      window.addEventListener('blur', handleWindowBlur);
      window.addEventListener('click', handleGlobalClick);
      window.addEventListener('mousemove', handleWindowMouseMove);
      window.addEventListener('scroll', handleCatalogScroll, { passive: true });
      document.addEventListener?.('pointerdown', handleGlobalPointerDown, true);
      document.addEventListener?.('focusin', handleGlobalFocusIn);
      document.addEventListener?.('visibilitychange', handleVisibilityChange);
      window.addEventListener('pagehide', saveProgressNow);
      window.addEventListener('pagehide', persistFlowState);
      document.addEventListener?.('fullscreenchange', fullscreenChanged);
      if (navigator.mediaSession) {
        const actions = { play: () => videoEl.value?.play(), pause: () => videoEl.value?.pause(), previoustrack: playPrevEpisode, nexttrack: playNextEpisode };
        for (const [name, handler] of Object.entries(actions)) {
          try { navigator.mediaSession.setActionHandler(name, handler); } catch (_) {}
        }
      }
      reportPresence();
      presenceTimer = setInterval(() => { reportPresence(); }, 5000);
      pendingReservationCancelTimer = setInterval(() => { retryPendingAutoCancels(); }, 60000);
      retryPendingAutoCancels();
      const updateClock = () => {
        try {
          const now = new Date();
          const pad = n => String(n).padStart(2, '0');
          clockText.value = `${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`;
        } catch (_) { clockText.value = ''; }
      };
      updateClock();
      clockTimer = setInterval(updateClock, 500);
      const refreshNetSpeed = async () => {
        if (!showNetSpeed.value) { netSpeedBps.value = 0; return; }
        try {
          const res = await fetch('/api/viewers', { headers: deviceHeaders(), cache: 'no-store' });
          const data = await res.json().catch(() => ({}));
          if (res.ok && data?.success && Array.isArray(data.viewers)) {
            const self = data.viewers.find(item => item.current);
            netSpeedBps.value = Math.max(0, Number(self?.download_bps) || 0);
          }
        } catch {}
      };
      refreshNetSpeed();
      netSpeedTimer = setInterval(refreshNetSpeed, 1000);
      // 观看设备弹窗打开时每 2 秒刷新一次在线设备
      accountSessionsPollTimer = setInterval(() => {
        if (showDeviceModal.value && !document.hidden) {
          loadViewers(true);
        }
      }, 2000);
      // 定时每 2 秒静默上报进度（与手机端一致）
      progressTimer = setInterval(() => {
        if (viewMode.value === 'theater' && isPlaying.value) {
          saveProgressNow({ periodic: true });
        }
      }, 2000);
      // 每 2 秒检查一次播放进度，停滞超时后自动重试本集
      stallCheckTimer = setInterval(checkPlaybackStall, 2000);
    });

    onUnmounted(() => {
      bytevc2Session?.stop();
      stopAccountPolling();
      if (accountSessionsPollTimer) { clearInterval(accountSessionsPollTimer); accountSessionsPollTimer = null; }
      if (presenceTimer) { clearInterval(presenceTimer); presenceTimer = null; }
      if (pendingReservationCancelTimer) { clearInterval(pendingReservationCancelTimer); pendingReservationCancelTimer = null; }
      if (clockTimer) { clearInterval(clockTimer); clockTimer = null; }
      if (netSpeedTimer) { clearInterval(netSpeedTimer); netSpeedTimer = null; }
      clearVolumePopupHideTimer();
      clearInterval(stallCheckTimer);
      stopDanmakuAnimation();
      window.removeEventListener('keydown', handleKeyDown);
      stopDanmakuHold();
      window.removeEventListener('pointerup', stopDanmakuHold, true);
      window.removeEventListener('pointercancel', stopDanmakuHold, true);
      window.removeEventListener('blur', stopDanmakuHold);
      window.removeEventListener('pointerup', handleGlobalMouseBack, true);
      window.removeEventListener('mouseup', handleGlobalMouseBack, true);
      window.removeEventListener('auxclick', handleGlobalMouseBack, true);
      window.removeEventListener('wheel', handleGlobalWheel);
      window.removeEventListener('touchstart', handleGlobalTouchStart);
      window.removeEventListener('touchend', handleGlobalTouchEnd);
      window.removeEventListener('keyup', handleKeyUp);
      window.removeEventListener('blur', handleWindowBlur);
      cancelArrowHold();
      window.removeEventListener('click', handleGlobalClick);
      window.removeEventListener('mousemove', handleWindowMouseMove);
      window.removeEventListener('scroll', handleCatalogScroll);
      document.removeEventListener?.('pointerdown', handleGlobalPointerDown, true);
      document.removeEventListener?.('focusin', handleGlobalFocusIn);
      document.removeEventListener?.('visibilitychange', handleVisibilityChange);
      window.removeEventListener('pagehide', saveProgressNow);
      window.removeEventListener('pagehide', persistFlowState);
      document.removeEventListener?.('fullscreenchange', fullscreenChanged);
      clearDetailChromeTimer();
      clearFlowHomeChromeTimer();
      clearTimeout(toastTimer); clearTimeout(osdTimer); clearTimeout(episodeOsdTimer);
      if (volumeSaveTimer) clearTimeout(volumeSaveTimer);
      setControlsHidden(false);
      clearTimeout(controlsHideTimer);
      if (navigator.mediaSession) for (const name of ['play', 'pause', 'previoustrack', 'nexttrack']) {
        try { navigator.mediaSession.setActionHandler(name, null); } catch (_) {}
      }
      if (progressTimer) clearInterval(progressTimer);
    });

    return {
      savePreferences, danmakuEnabled, showDanmakuSettings, danmakuRows, danmakuOpacity, danmakuOpacityPercent, danmakuScrollSeconds, danmakuFontSize, danmakuLineHeight, danmakuLayerHeight, updateDanmakuScrollSeconds, updateDanmakuFontSize, updateDanmakuRows, updateDanmakuOpacityPercent, startDanmakuHold, stopDanmakuHold, handleDanmakuStepClick, danmakuLikesPriority, prioritizeDanmakuItems, danmakuItems, handleDanmakuHoverStart, handleDanmakuHoverEnd, buildCommentDanmakuItems, commentTextToDanmakuText, estimateDanmakuWidth, calculateRequiredGap, danmakuStatus, danmakuLayer, danmakuColor, toggleDanmaku, loadDanmaku,
      showClock, showNetSpeed, showHomeIntro, showHomeEpisodeInfo, showAccount, clockText, netSpeedBps, toggleDisplaySetting,
      toastText, osdMessage, episodeOsd, showEpisodeOsd, canSaveFrames, sidebarOpen, isScrubbing, previewTime, previewPercent, showPreview,
      isFullscreen, isControlsHidden, resetControlsTimer, clearControlsTimer, setControlsHidden, handleWindowMouseMove,
      flowHomeChromeVisible, showFlowHomeChrome, hideFlowHomeChrome, handleFlowHomeUserActivity,
      detailChromeVisible, hideDetailChrome, showDetailChrome, handleStagePointerEnter, handleStagePointerMove, handleStagePointerLeave, handleStagePointerDown,
      previewSeek, seekFromSlider, startScrubbing, finishScrubbing,
      viewMode,
      currentTab,
      searchKeyword, searchHistory, showSearchHistory, showSearchInput, toggleSearchInput, closeSearchInput, updateSearchHistory, selectSearchHistory, onSearchFocusOut,
      hotTags,
      currentDramas,
      currentPage,
      loadingCatalog,
      loadingMoreCatalog,
      catalogSentinel,
      hasMore,
      rankingMeta, rankingMetaLoading, rankingMetaError, rankingGroup, rankingBoard, rankingGender,
      rankingGroups, currentRankingGroup, currentRankingBoards, currentRankingBoard, rankingGenderOptions, isActorRanking, isCharacterRanking,
      filterRows, filterSelections, isMultiFilterType, isFilterSelected,
      loadRankingMeta, retryRankingMeta, selectRankingGroup, selectRankingBoard, selectRankingGender, selectFilterOption, handleRankingPersonClick,
      videoEl,
      activeSeries,
      activeEpisodes,
      activeEpisodeIndex,
      isFavorited,
      isLiked,
      likeBusy,
      likeCount,
      favoriteCount,
      formatCount,
      toggleLikeCurrent,
      isPlaying,
      isBuffering,
      loadingSeries,
      videoErrorMessage,
      currentTime,
      duration,
      bufferedPercent,
      playedPercent,
      playbackRate, isFastForwardHold, holdRate, showSpeedMenu, selectSpeed,
      qualityOptions, videoQuality, showQualityMenu, qualityButtonText, selectQuality,
      volume,
      isMuted,
      showVolumeSlider, toggleVolumeSlider, closeVolumePopup, handleVolumePopupEnter, handleVolumePopupLeave,
      videoResolution, resolutionText, resolutionTitle, hevcSupported,
      currentGroup,
      currentStreamUrl,
      episodeGroups,
      currentGroupEpisodes,
      loadCatalog,
      loadMoreCatalog,
      checkCatalogAutoLoad,
      loadPreferences, loadSearchHistory,
      handleCatalogScroll,
      mineRefreshing, refreshMineList, reservationOnlineRefreshing, refreshReservationOnline, showBackToTop, scrollToCatalogTop, updateBackToTopVisibility,
      handleSearch,
      quickSearch,
      switchTab, openMineTab, switchMineTab,
      isMineTab,
      changePage,
      goHome,
      isAutoFlowTab, autoFlowActive, flowBootLoading, flowBootError, flowExhausted, flowDetailOpen, flowImmersive, flowSwitching, introExpanded, formatFlowIntro,
      enterFlowDetail, toggleIntroExpanded, handlePlayerContextMenu, handleGlobalMouseBack, startAutoFlow, retryAutoFlow, playNextSeriesFlow, playPrevSeriesFlow,
      markSeriesSwiped, isSeriesSwiped, handleGlobalWheel, handleGlobalPointerDown, handleGlobalClick, handleGlobalTouchStart, handleGlobalTouchEnd,
      openTheater,
      closeTheater,
      switchEpisode,
      playPrevEpisode,
      playNextEpisode,
      playPrevDetailEpisode,
      playNextDetailEpisode,
      togglePlay,
      seekByClick,
      changeSpeed,
      changeVolume,
      toggleMute,
      toggleFullscreen,
      fitMode,
      toggleFitMode,
      handleVideoClick,
      toggleFavCurrent,
      onPlay,
      onPause,
      onCanPlay,
      onLoadedMetadata,
      onTimeUpdate,
      onEnded,
      onVideoError,
      checkPlaybackStall,
      notePlaybackProgress,
      resetStallWatchdog,
      retryCurrentEpisode,
      formatTime,
      isEpisodeWatched,
      onImageError,
      keepPlayerFocus,
      actors,
      actorPage,
      actorGender,
      actorHasMore,
      actorRankDate,
      loadingActors,
      activeActor,
      activeActorDetail,
      actorWorks,
      actorWorksOffset,
      actorWorksTotal,
      actorWorksHasMore,
      loadingActorWorks,
      loadingMoreWorks,
      actorWorksError,
      loadActorRankings,
      changeActorPage,
      switchActorGender,
      openActorDetail,
      closeActorDetail,
      loadMoreActorWorks,
      handleActorWorksScroll,
      retryLoadActorWorks,
      switchToRelatedActor,
      playActorWork,
      getRankChangeClass,
      onAvatarError,
      catalogError,
      onActorModalKeydown,
      showDramaDetailModal,
      openDramaDetail, sidebarIntroExpanded, toggleSidebarIntro,
      closeDramaDetail,
      openActorFromDrama,
      onDramaModalKeydown,
      relatedSeasons, reservedSeriesIds, reservationBusyId, favoriteBusyId, historyBusyId, reservationOnline, switchReservationOnline, toggleReservation, handlePosterCardClick, cancelReservationItem, cancelFavoriteItem, deleteHistoryItem, reservationPublishLabel, reservationPublishTitle, formatReservationPublishAt, upcomingNextSeason, upcomingNextError, toggleUpcomingNextReservation, dismissUpcomingNextSeason,
      loadAccountFavorites, loadAccountHistory, getAccountHistoryEntry, syncAccountProgress, saveProgressNow,
      isCheckingSeasons,
      seriesBaseTitle,
      showSeasonsModal,
      sidebarTab,
      titleCopied,
      copyDramaTitle,
      openSeasonsModal,
      closeSeasonsModal,
      onSeasonsModalKeydown,
      selectSeason,
      searchSeriesGlobally,
      openSeasonsModalFromDetail,
      parseSeasonInfo,
      fetchRelatedSeasons,
      showAppMenu,
      showAboutModal, showDisclaimerModal, openDisclaimerModal, closeDisclaimerModal, appVersion,
      updateState, updateInfo, updateError, checkForUpdate,
      sourcePackUpdateState, sourcePackUpdateInfo, sourcePackUpdateError, sourcePackUpdateMessage, checkSourcePackUpdate,
      showSoftwareUpdateModal, softwareUpdateCheck, softwareUpdateStatus, softwareUpdateLoading, softwareUpdateBusy, softwareUpdateActive, openSoftwareUpdateModal, closeSoftwareUpdateModal, refreshSoftwareUpdate, startSoftwareUpdate, formatUpdateState, formatUpdateSize, formatUpdateTime,
      showDownloadModal, downloadPlatform, downloadTabs, downloadInfo, downloadLoading, downloadError, activeDownload, openDownloadModal, closeDownloadModal, refreshDownloadInfo, openDownloadLink,
      showShortcutsModal,
      toggleAppMenu,
      closeAppMenu,
      openAboutModal,
      closeAboutModal,
      openShortcutsModal,
      closeShortcutsModal,
      openLogDir,
      openLogFile,
      openGithubRepo,
      currentDeviceId,
      resetDevice,
      isResettingDevice,
      account, accountToken, restoreAccount, showAccountModal, accountTab, accountError, accountBusy,
      qrLoading, qrImage, qrStatus, smsRegions, smsRegionCode, smsPhone, smsCode, smsLoginId,
      smsSending, smsLoggingIn, smsRetryAfter, smsVerification, smsVerifyStatus,
      openAccountModal, closeAccountModal, switchAccountTab, startQrLogin, sendSmsCode, loginWithSms,
      logoutAccount, accountAvatarProxy, onAccountAvatarError,
      showDeviceModal, openDeviceModal, closeDeviceModal, openLoginFromDeviceModal,
      viewers, sortedViewers, viewersLoading, loadViewers, viewerDisplayName, viewerPlatformLabel, viewerShowTraffic, startEditViewerName, saveViewerName, cancelEditViewerName,
      revokeAllDevices, clearLocalLoginInfo,
      deviceId, accountSessions, accountSessionsLoading, deviceCopied,
      loadAccountSessions, revokeAccountSession, copyDeviceId, clearClientLocalDataAndReload,
      editingSessionId, editingSessionName, sessionRenameBusy, trafficResetBusyId, startEditSessionName, cancelEditSessionName, saveSessionName, formatTrafficSpeed, formatTrafficVolume, resetSessionTraffic,
      randomMode, randomLoading, playRandomSeries, toggleRandomMode, prefetchNext,
      openSidebarTab, comments, commentsTotal, commentsLoaded, commentsHasMore, commentsLoading, commentsError,
      commentText, commentSending, replyTarget, commentReplyState, loadComments, loadMoreComments,
      loadReplies, toggleReplies, startReply, cancelReply, submitComment, likeComment, likeReply,
      deleteComment, deleteReply, formatCommentTime, parseCommentRichText, replyCommentText, commentPreviewReplies, commentImagePreview, openCommentImage, onCommentImageError, onCommentEmojiError, danmakuInput, danmakuSending, sendDanmaku
    };
  }
});
if (typeof window !== 'undefined') {
  window.__app = app.mount('#app');
} else {
  app.mount('#app');
}
