#include <windows.h>
#include <d2d1.h>
#include <dispatcherqueue.h>
#include <dwmapi.h>
#include <windows.graphics.interop.h>
#include <windows.ui.composition.interop.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Graphics.h>
#include <winrt/Windows.System.h>
#include <winrt/Windows.UI.Composition.h>
#include <winrt/Windows.UI.Composition.Desktop.h>

#include <algorithm>
#include <cmath>
#include <cwchar>
#include <iterator>
#include <memory>
#include <utility>

namespace {

using namespace winrt;
using namespace Windows::System;
using namespace Windows::UI::Composition;
using namespace Windows::UI::Composition::Desktop;

// The projected WinRT APIs and this Win32 attribute coexist from Windows 11 onward.
constexpr DWORD hostBackdropAttribute = 17; // DWMWA_USE_HOSTBACKDROPBRUSH
constexpr int maxOutlineFloats = 1024;

struct PopupLookup {
    HWND owner;
    void* popupState;
    HWND window = nullptr;
};

BOOL CALLBACK findPopup(HWND candidate, LPARAM opaque) {
    auto& lookup = *reinterpret_cast<PopupLookup*>(opaque);
    // Nucleus 2.5.18 stores its live native popup handle in this HWND's GWLP_USERDATA.
    if (GetWindow(candidate, GW_OWNER) != lookup.owner ||
        GetWindowLongPtrW(candidate, GWLP_USERDATA) != reinterpret_cast<LONG_PTR>(lookup.popupState)) return TRUE;

    wchar_t name[32]{};
    if (GetClassNameW(candidate, name, static_cast<int>(std::size(name))) &&
        std::wcscmp(name, L"NucleusTaoPopupCls") == 0) {
        lookup.window = candidate;
        return FALSE;
    }
    return TRUE;
}

struct CompositionThread {
    DispatcherQueueController dispatcher{nullptr};
    Compositor compositor{nullptr};
    com_ptr<ID2D1Factory> geometryFactory;
    bool apartmentInitialized = false;

    ~CompositionThread() {
        geometryFactory = nullptr;
        compositor = nullptr;
        dispatcher = nullptr;
        if (apartmentInitialized) uninit_apartment();
    }

    void initialize() {
        // Tao owns this STA and its native message pump. Keep our queue available between popups.
        if (!apartmentInitialized) {
            init_apartment(apartment_type::single_threaded);
            apartmentInitialized = true;
        }
        if (!dispatcher && !DispatcherQueue::GetForCurrentThread()) {
            DispatcherQueueOptions options{sizeof(options), DQTYPE_THREAD_CURRENT, DQTAT_COM_NONE};
            check_hresult(CreateDispatcherQueueController(options,
                reinterpret_cast<ABI::Windows::System::IDispatcherQueueController**>(put_abi(dispatcher))));
        }
        if (!compositor) compositor = Compositor();
        if (!geometryFactory) {
            check_hresult(D2D1CreateFactory(D2D1_FACTORY_TYPE_MULTI_THREADED, geometryFactory.put()));
        }
    }
};

CompositionThread& compositionThread() {
    static thread_local CompositionThread state;
    return state;
}

struct CompositionGeometrySource : implements<CompositionGeometrySource,
    Windows::Graphics::IGeometrySource2D, ABI::Windows::Graphics::IGeometrySource2DInterop> {
    explicit CompositionGeometrySource(com_ptr<ID2D1Geometry> geometry) : geometry(std::move(geometry)) {}

    HRESULT STDMETHODCALLTYPE GetGeometry(ID2D1Geometry** result) noexcept override {
        geometry.copy_to(result);
        return S_OK;
    }

    HRESULT STDMETHODCALLTYPE TryGetGeometryUsingFactory(ID2D1Factory*, ID2D1Geometry** result) noexcept override {
        *result = nullptr;
        return E_NOTIMPL;
    }

    com_ptr<ID2D1Geometry> geometry;
};

com_ptr<ID2D1PathGeometry> outlineGeometry(ID2D1Factory& factory, const float* data, int count) {
    if (!data || count < 4 || count > maxOutlineFloats) return nullptr;

    com_ptr<ID2D1PathGeometry> path;
    check_hresult(factory.CreatePathGeometry(path.put()));
    com_ptr<ID2D1GeometrySink> sink;
    check_hresult(path->Open(sink.put()));
    sink->SetFillMode(D2D1_FILL_MODE_WINDING);

    constexpr int pointCounts[]{1, 1, 2, 3, 0};
    bool open = false;
    for (int position = 0; position < count;) {
        const float operation = data[position++];
        if (!std::isfinite(operation) || operation < 0.f || operation > 4.f) return nullptr;
        const auto opcode = static_cast<int>(operation);
        if (operation != static_cast<float>(opcode) || (opcode == 0 ? open : !open)) return nullptr;
        const auto arguments = pointCounts[opcode] * 2;
        if (arguments > count - position) return nullptr;
        const auto* coordinates = data + position;
        if (!std::all_of(coordinates, coordinates + arguments,
                [](float coordinate) { return std::isfinite(coordinate); })) return nullptr;
        const auto point = [coordinates](int index) {
            return D2D1_POINT_2F{coordinates[index * 2], coordinates[index * 2 + 1]};
        };

        switch (opcode) {
        case 0:
            sink->BeginFigure(point(0), D2D1_FIGURE_BEGIN_FILLED);
            open = true;
            break;
        case 1:
            sink->AddLine(point(0));
            break;
        case 2:
            sink->AddQuadraticBezier(D2D1_QUADRATIC_BEZIER_SEGMENT{point(0), point(1)});
            break;
        case 3:
            sink->AddBezier(D2D1_BEZIER_SEGMENT{point(0), point(1), point(2)});
            break;
        case 4:
            sink->EndFigure(D2D1_FIGURE_END_CLOSED);
            open = false;
            break;
        }
        position += arguments;
    }
    if (open) return nullptr;
    check_hresult(sink->Close());
    return path;
}

struct ShortcutBackdrop {
    explicit ShortcutBackdrop(HWND window) : window(window), threadId(GetCurrentThreadId()) {}
    ~ShortcutBackdrop() {
        if (target) {
            try { target.Root(nullptr); } catch (...) {}
        }
        if (attributeChanged) {
            DwmSetWindowAttribute(window, hostBackdropAttribute, &previousAttribute, sizeof(previousAttribute));
        }
    }

    void hide() noexcept {
        try { body.Opacity(0.f); } catch (...) {}
    }

    HWND window;
    DWORD threadId;
    BOOL previousAttribute = FALSE;
    bool attributeChanged = false;
    DesktopWindowTarget target{nullptr};
    SpriteVisual body{nullptr};
    CompositionPathGeometry outline{nullptr};
};

} // namespace

extern "C" __declspec(dllexport) void* nngShortcutBackdropCreate(HWND owner, void* popupState) noexcept {
    if (!owner || !popupState || GetWindowThreadProcessId(owner, nullptr) != GetCurrentThreadId()) return nullptr;
    PopupLookup lookup{owner, popupState};
    EnumThreadWindows(GetCurrentThreadId(), findPopup, reinterpret_cast<LPARAM>(&lookup));
    auto window = lookup.window;
    if (!window) return nullptr;

    try {
        auto backdrop = std::make_unique<ShortcutBackdrop>(window);
        DwmGetWindowAttribute(window, hostBackdropAttribute, &backdrop->previousAttribute, sizeof(BOOL));
        const BOOL enable = TRUE;
        if (FAILED(DwmSetWindowAttribute(window, hostBackdropAttribute, &enable, sizeof(enable)))) return nullptr;
        backdrop->attributeChanged = true;

        auto& thread = compositionThread();
        thread.initialize();
        auto desktop = thread.compositor.as<ABI::Windows::UI::Composition::Desktop::ICompositorDesktopInterop>();
        // Tao's foreground already occupies the topmost target on this HWND.
        check_hresult(desktop->CreateDesktopWindowTarget(window, false,
            reinterpret_cast<ABI::Windows::UI::Composition::Desktop::IDesktopWindowTarget**>(put_abi(backdrop->target))));
        backdrop->outline = thread.compositor.CreatePathGeometry();
        backdrop->body = thread.compositor.CreateSpriteVisual();
        backdrop->body.RelativeSizeAdjustment({1.f, 1.f});
        backdrop->body.Opacity(0.f);
        backdrop->body.Brush(thread.compositor.CreateHostBackdropBrush());
        backdrop->body.Clip(thread.compositor.CreateGeometricClip(backdrop->outline));
        backdrop->target.Root(backdrop->body);
        return backdrop.release();
    } catch (...) {
        return nullptr;
    }
}

extern "C" __declspec(dllexport) int nngShortcutBackdropUpdate(
    void* handle, const float* path, int count, float opacity) noexcept {
    if (!handle) return 0;
    auto& backdrop = *static_cast<ShortcutBackdrop*>(handle);
    if (backdrop.threadId != GetCurrentThreadId()) return 0;

    try {
        if (!std::isfinite(opacity) || opacity < 0.f || opacity > 1.f) {
            backdrop.hide();
            return 0;
        }
        if (opacity == 0.f || count == 0) {
            backdrop.hide();
            return 1;
        }
        auto outline = outlineGeometry(*compositionThread().geometryFactory, path, count);
        if (!outline) {
            backdrop.hide();
            return 0;
        }
        backdrop.outline.Path(CompositionPath(make<CompositionGeometrySource>(outline.as<ID2D1Geometry>())));
        backdrop.body.Opacity(opacity);
        return 1;
    } catch (...) {
        backdrop.hide();
        return 0;
    }
}

extern "C" __declspec(dllexport) void nngShortcutBackdropClose(void* handle) noexcept {
    delete static_cast<ShortcutBackdrop*>(handle);
}
